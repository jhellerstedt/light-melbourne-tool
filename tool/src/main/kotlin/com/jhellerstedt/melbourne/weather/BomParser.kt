package com.jhellerstedt.melbourne.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

data class BomPlaceFix(
    val placeId: String,
    val gridX: Int,
    val gridY: Int,
    val stationId: String?,
)

data class BomObservation(
    val temperatureC: Double?,
    val windMps: Double?,
    val rainMm: Double? = null,
)

data class BomHourlyPoint(
    val timeUtc: Instant,
    val temperatureC: Double?,
    val windMps: Double?,
    val uvClearSky: Double?,
)

data class BomThreeHourlyPoint(
    val startUtc: Instant,
    val endUtc: Instant,
    val rainChancePercent: Double?,
)

data class MelbourneWeather(
    val currentTempC: Double?,
    val currentWindMps: Double?,
    val currentRainMm: Double?,
    val currentUvClearSky: Double?,
    val nextHourTempC: Double?,
    val nextHourWindMps: Double?,
    val rainChance3hPercent: Double?,
    val uvClearSky: Double?,
)

private val json = Json { ignoreUnknownKeys = true }

fun parsePlaceSearch(body: String): BomPlaceFix {
    val root = json.parseToJsonElement(body).jsonObject
    val place = root["place"]?.jsonObject ?: error("BOM place search missing place")
    val grid = root["coordinate_information"]?.jsonObject
        ?.get("gridcells")?.jsonObject
        ?.get("forecast")?.jsonObject
        ?: place["gridcells"]?.jsonObject?.get("forecast")?.jsonObject
        ?: error("BOM place search missing forecast grid")
    return BomPlaceFix(
        placeId = place.string("id") ?: error("BOM place id missing"),
        gridX = grid.int("x") ?: error("BOM grid x missing"),
        gridY = grid.int("y") ?: error("BOM grid y missing"),
        stationId = stationIdFromPlace(place),
    )
}

fun parsePlaceDetailsStation(body: String): String? {
    val root = json.parseToJsonElement(body).jsonObject
    val place = root["place"]?.jsonObject ?: return null
    return stationIdFromPlace(place)
}

fun parseObservation(body: String): BomObservation {
    val root = json.parseToJsonElement(body).jsonObject
    val obs = root["obs"]?.jsonObject ?: return BomObservation(null, null)
    val temp = obs["temp"]?.jsonObject?.double("dry_bulb_1min_cel")
    val wind = obs["wind"]?.jsonObject?.double("speed_10m_mps")
    val rain = obs["precip"]?.jsonObject?.double("1h_total_mm")
    return BomObservation(temp, wind, rain)
}

fun parseHourly(body: String): List<BomHourlyPoint> {
    val root = json.parseToJsonElement(body).jsonObject
    val days = root["fcst"]?.jsonArray ?: return emptyList()
    val points = mutableListOf<BomHourlyPoint>()
    for (day in days) {
        val hours = day.jsonObject["1hourly"]?.jsonArray ?: continue
        for (hour in hours) {
            val obj = hour.jsonObject
            val time = obj.string("time_utc") ?: continue
            val air = obj["atm"]?.jsonObject?.get("surf_air")?.jsonObject
            points += BomHourlyPoint(
                timeUtc = Instant.parse(time),
                temperatureC = air?.double("temp_cel"),
                windMps = air?.get("wind")?.jsonObject?.double("speed_10m_avg_mps"),
                uvClearSky = air?.get("radiation")?.jsonObject?.double("uv_clear_sky_code"),
            )
        }
    }
    return points
}

fun parseThreeHourly(body: String): List<BomThreeHourlyPoint> {
    val root = json.parseToJsonElement(body).jsonObject
    val days = root["fcst"]?.jsonArray ?: return emptyList()
    val points = mutableListOf<BomThreeHourlyPoint>()
    for (day in days) {
        val slots = day.jsonObject["3hourly"]?.jsonArray ?: continue
        for (slot in slots) {
            val obj = slot.jsonObject
            val start = obj.string("start_time_utc") ?: continue
            val end = obj.string("end_time_utc") ?: continue
            val rain = obj["atm"]?.jsonObject
                ?.get("surf_air")?.jsonObject
                ?.get("precip")?.jsonObject
                ?.double("precip_any_probability_percent")
            points += BomThreeHourlyPoint(
                startUtc = Instant.parse(start),
                endUtc = Instant.parse(end),
                rainChancePercent = rain,
            )
        }
    }
    return points
}

fun assembleWeather(
    observation: BomObservation?,
    hourly: List<BomHourlyPoint>,
    threeHourly: List<BomThreeHourlyPoint>,
    now: Instant,
): MelbourneWeather {
    val currentHour = hourly.lastOrNull { !it.timeUtc.isAfter(now) } ?: hourly.firstOrNull()
    val nextHour = hourly.firstOrNull { it.timeUtc.isAfter(now) } ?: currentHour
    val currentRainSlot = threeHourly.firstOrNull { now >= it.startUtc && now < it.endUtc }
        ?: threeHourly.firstOrNull { it.endUtc.isAfter(now) }
    val forecastRain = currentRainSlot?.let { current ->
        threeHourly.firstOrNull { it.startUtc >= current.endUtc }
    } ?: currentRainSlot
    return MelbourneWeather(
        currentTempC = observation?.temperatureC,
        currentWindMps = observation?.windMps,
        currentRainMm = observation?.rainMm,
        currentUvClearSky = currentHour?.uvClearSky,
        nextHourTempC = nextHour?.temperatureC,
        nextHourWindMps = nextHour?.windMps,
        rainChance3hPercent = forecastRain?.rainChancePercent,
        uvClearSky = nextHour?.uvClearSky,
    )
}

private fun stationIdFromPlace(place: JsonObject): String? {
    if (place.string("type") == "bom_stn" || place.string("feature_code") == "bom_stn") {
        return place.string("id")
    }
    return nearestStationId(place)
}

private fun nearestStationId(place: JsonObject): String? {
    val nearby = place["location_hierarchy"]?.jsonObject?.get("nearby") as? JsonArray ?: return null
    return nearby
        .map { it.jsonObject }
        .filter { it.string("type") == "bom_stn" || it.string("feature_code") == "bom_stn" }
        .minByOrNull { it.double("distance") ?: Double.MAX_VALUE }
        ?.string("id")
}

private fun JsonObject.string(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull

private fun JsonObject.double(key: String): Double? =
    this[key]?.jsonPrimitive?.doubleOrNull

private fun JsonObject.int(key: String): Int? =
    this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
