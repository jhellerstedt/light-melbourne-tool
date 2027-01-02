package com.jhellerstedt.melbourne.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.Instant

const val WEATHER_FORECAST_HOURS = 6L

data class BomForecastSnapshot(
    val observation: BomObservation?,
    val hourly: List<BomHourlyPoint>,
    val threeHourly: List<BomThreeHourlyPoint>,
)

data class WeatherForecastCache(
    val fetchedAt: Instant,
    val latitude: Double,
    val longitude: Double,
    val observation: BomObservation?,
    val hourly: List<BomHourlyPoint>,
    val threeHourly: List<BomThreeHourlyPoint>,
    val arpansa: ArpansaReading?,
) {
    fun weatherAt(now: Instant): MelbourneWeather {
        return assembleWeather(observation, hourly, threeHourly, now)
            .withArpansaUv(arpansa, now)
    }

    fun canShow(now: Instant): Boolean = weatherAt(now).hasDisplayValues()

    fun isStale(now: Instant): Boolean {
        val age = Duration.between(fetchedAt, now)
        if (age > Duration.ofHours(WEATHER_FORECAST_HOURS)) return true
        if (age < Duration.ofMinutes(-2)) return true
        val lastHour = hourly.maxOfOrNull { it.timeUtc }
        return lastHour != null && lastHour.isBefore(now)
    }

    fun encode(): String {
        val json = Json { ignoreUnknownKeys = true }
        return json.encodeToString(JsonObject.serializer(), toJson())
    }

    private fun toJson(): JsonObject = buildJsonObject {
        put("fetchedAt", fetchedAt.toString())
        put("lat", latitude)
        put("lon", longitude)
        observation?.temperatureC?.let { put("obsTemp", it) }
        observation?.windMps?.let { put("obsWind", it) }
        observation?.rainMm?.let { put("obsRain", it) }
        put(
            "hourly",
            buildJsonArray {
                hourly.forEach { point ->
                    add(
                        buildJsonObject {
                            put("t", point.timeUtc.toString())
                            point.temperatureC?.let { put("temp", it) }
                            point.windMps?.let { put("wind", it) }
                            point.uvClearSky?.let { put("uv", it) }
                        },
                    )
                }
            },
        )
        put(
            "rain",
            buildJsonArray {
                threeHourly.forEach { slot ->
                    add(
                        buildJsonObject {
                            put("start", slot.startUtc.toString())
                            put("end", slot.endUtc.toString())
                            slot.rainChancePercent?.let { put("chance", it) }
                        },
                    )
                }
            },
        )
        arpansa?.let { reading ->
            put("uvIndex", reading.index)
            put("uvAt", reading.observedAt.toString())
            put("uvStatus", reading.status)
        }
    }

    companion object {
        fun fromSnapshot(
            snapshot: BomForecastSnapshot,
            arpansa: ArpansaReading?,
            latitude: Double,
            longitude: Double,
            now: Instant,
        ): WeatherForecastCache {
            val horizon = now.plus(Duration.ofHours(WEATHER_FORECAST_HOURS))
            val currentHour = snapshot.hourly.lastOrNull { !it.timeUtc.isAfter(now) }
            val hourly = snapshot.hourly.filter { point ->
                val inWindow = !point.timeUtc.isBefore(now) && !point.timeUtc.isAfter(horizon)
                inWindow || point == currentHour
            }.ifEmpty {
                snapshot.hourly.filter { !it.timeUtc.isAfter(horizon) }
            }
            val threeHourly = snapshot.threeHourly.filter { slot ->
                slot.endUtc.isAfter(now) && !slot.startUtc.isAfter(horizon)
            }.ifEmpty { snapshot.threeHourly }
            return WeatherForecastCache(
                fetchedAt = now,
                latitude = latitude,
                longitude = longitude,
                observation = snapshot.observation,
                hourly = hourly,
                threeHourly = threeHourly,
                arpansa = arpansa,
            )
        }

        fun decode(body: String?): WeatherForecastCache? {
            if (body.isNullOrBlank()) return null
            val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val fetchedAt = obj.instant("fetchedAt") ?: return null
            val latitude = obj.double("lat") ?: return null
            val longitude = obj.double("lon") ?: return null
            val observation = if (obj.hasAny("obsTemp", "obsWind", "obsRain")) {
                BomObservation(
                    temperatureC = obj.double("obsTemp"),
                    windMps = obj.double("obsWind"),
                    rainMm = obj.double("obsRain"),
                )
            } else {
                null
            }
            val hourly = obj["hourly"]?.let { element ->
                runCatching { element.jsonArray }.getOrNull()?.mapNotNull { item ->
                    val point = item as? JsonObject ?: return@mapNotNull null
                    val time = point.instant("t") ?: return@mapNotNull null
                    BomHourlyPoint(
                        timeUtc = time,
                        temperatureC = point.double("temp"),
                        windMps = point.double("wind"),
                        uvClearSky = point.double("uv"),
                    )
                }
            }.orEmpty()
            val threeHourly = obj["rain"]?.let { element ->
                runCatching { element.jsonArray }.getOrNull()?.mapNotNull { item ->
                    val slot = item as? JsonObject ?: return@mapNotNull null
                    val start = slot.instant("start") ?: return@mapNotNull null
                    val end = slot.instant("end") ?: return@mapNotNull null
                    BomThreeHourlyPoint(
                        startUtc = start,
                        endUtc = end,
                        rainChancePercent = slot.double("chance"),
                    )
                }
            }.orEmpty()
            val arpansa = obj.double("uvIndex")?.let { index ->
                val observedAt = obj.instant("uvAt") ?: return@let null
                val status = obj.string("uvStatus") ?: return@let null
                ArpansaReading(index = index, observedAt = observedAt, status = status)
            }
            return WeatherForecastCache(
                fetchedAt = fetchedAt,
                latitude = latitude,
                longitude = longitude,
                observation = observation,
                hourly = hourly,
                threeHourly = threeHourly,
                arpansa = arpansa,
            )
        }
    }
}

fun MelbourneWeather.hasDisplayValues(): Boolean {
    return currentTempC != null ||
        currentWindMps != null ||
        currentRainMm != null ||
        currentUvClearSky != null ||
        nextHourTempC != null ||
        nextHourWindMps != null ||
        rainChance3hPercent != null ||
        uvClearSky != null
}

fun weatherCellsFor(weather: MelbourneWeather, units: UnitSystem): Pair<WeatherCells, WeatherCells> {
    return weatherCells(
        temp = weather.currentTempC?.let { value -> formatTemperature(value, units) },
        rain = weather.currentRainMm?.let(::formatRainMm),
        wind = weather.currentWindMps?.let { value -> formatWindKmh(value, units) },
        uv = weather.currentUvClearSky?.let(::formatUv),
    ) to weatherCells(
        temp = weather.nextHourTempC?.let { value -> formatTemperature(value, units) },
        rain = weather.rainChance3hPercent?.let(::formatRainChance),
        wind = weather.nextHourWindMps?.let { value -> formatWindKmh(value, units) },
        uv = weather.uvClearSky?.let(::formatUv),
    )
}

private fun JsonObject.string(key: String): String? {
    val value = this[key] ?: return null
    if (value is JsonNull) return null
    return value.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
}

private fun JsonObject.double(key: String): Double? =
    this[key]?.jsonPrimitive?.doubleOrNull

private fun JsonObject.instant(key: String): Instant? =
    string(key)?.let { runCatching { Instant.parse(it) }.getOrNull() }

private fun JsonObject.hasAny(vararg keys: String): Boolean =
    keys.any { key -> this[key] != null && this[key] !is JsonNull }
