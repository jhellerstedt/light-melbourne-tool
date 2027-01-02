package com.jhellerstedt.melbourne.weather

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant

private const val BOM_BASE = "https://api.bom.gov.au/apikey/v1"
private const val USER_AGENT = "light-melbourne-tool/1.0"

class BomWeatherClient(
    private val stations: List<BomStation> = emptyList(),
) {
    private val client = HttpClient(OkHttp)

    suspend fun fetch(latitude: Double, longitude: Double, now: Instant = Instant.now()): MelbourneWeather {
        val snapshot = fetchSnapshot(latitude, longitude)
        return assembleWeather(snapshot.observation, snapshot.hourly, snapshot.threeHourly, now)
    }

    suspend fun fetchSnapshot(latitude: Double, longitude: Double): BomForecastSnapshot {
        val coordinate = URLEncoder.encode("\"$longitude,$latitude\"", StandardCharsets.UTF_8.name())
        val searchBody = get("$BOM_BASE/locations/places/search?coordinate=$coordinate")
        val place = parsePlaceSearch(searchBody)
        val stationIds = buildList {
            place.stationId?.let(::add)
            if (place.stationId == null) {
                parsePlaceDetailsStation(get("$BOM_BASE/locations/places/details/place/${place.placeId}"))
                    ?.let(::add)
            }
            nearestObservationStations(latitude, longitude, stations).forEach { add(it.id) }
        }.distinct()
        val observation = stationIds.firstNotNullOfOrNull { id ->
            runCatching {
                parseObservation(get("$BOM_BASE/observations/latest/$id/atm/surf_air?include_qc_results=false"))
            }.getOrNull()?.takeIf { it.temperatureC != null || it.windMps != null }
        }
        val hourly = parseHourly(
            get("$BOM_BASE/forecasts/1hourly/${place.gridX}/${place.gridY}?timezone=Australia/Melbourne"),
        )
        val threeHourly = parseThreeHourly(
            get("$BOM_BASE/forecasts/3hourly/${place.gridX}/${place.gridY}?timezone=Australia/Melbourne"),
        )
        return BomForecastSnapshot(observation, hourly, threeHourly)
    }

    fun close() {
        client.close()
    }

    private suspend fun get(url: String): String {
        val response = client.get(url) {
            header("User-Agent", USER_AGENT)
            header("Accept", "application/json")
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw IllegalStateException("BOM HTTP ${response.status.value}")
        }
        return body
    }
}
