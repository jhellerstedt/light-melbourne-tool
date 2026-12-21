package com.jhellerstedt.melbourne.transit

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant

const val TRANSIT_BASE = "https://external.transitapp.com"
private const val NEARBY_STOPS = "/v4/public/nearby_stops"
private const val STOP_DEPARTURES = "/v4/public/stop_departures"

data class TransitHttpResponse(
    val status: Int,
    val body: String,
)

fun interface TransitHttp {
    suspend fun get(
        url: String,
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
    ): TransitHttpResponse
}

class KtorTransitHttp(
    private val client: HttpClient = HttpClient(OkHttp),
) : TransitHttp {
    override suspend fun get(
        url: String,
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
    ): TransitHttpResponse {
        val encoded = query.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        val full = if (encoded.isEmpty()) url else "$url?$encoded"
        val response = client.get(full) {
            headers.forEach { (name, value) -> header(name, value) }
            header("Accept", "application/json")
        }
        return TransitHttpResponse(response.status.value, response.bodyAsText())
    }

    fun close() {
        client.close()
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())
}

class TransitApiClient(
    private val apiKey: String,
    private val http: TransitHttp,
    private val quota: TransitQuota,
    private val clock: () -> Instant = { Instant.now() },
) {
    private val mutex = Mutex()
    var blockedUntilSuccess: Boolean = false
        private set

    val hasKey: Boolean get() = apiKey.isNotBlank()

    suspend fun nearbyStops(
        latitude: Double,
        longitude: Double,
        maxDistanceMeters: Int,
    ): List<NearbyTransitStop>? {
        val body = get(
            NEARBY_STOPS,
            mapOf(
                "lat" to latitude.toString(),
                "lon" to longitude.toString(),
                "max_distance" to maxDistanceMeters.coerceIn(1, 1500).toString(),
            ),
        ) ?: return null
        return parseNearbyStops(body)
    }

    suspend fun stopDepartures(globalStopIds: List<String>): List<TransitRouteDeparture>? {
        if (globalStopIds.isEmpty()) return null
        val body = get(
            STOP_DEPARTURES,
            mapOf(
                "global_stop_ids" to globalStopIds.joinToString(","),
                "should_update_realtime" to "true",
                "max_num_departures" to "10",
                "include_stops_and_shapes" to "false",
            ),
        ) ?: return null
        return parseStopDepartures(body)
    }

    private suspend fun get(path: String, query: Map<String, String>): String? {
        if (apiKey.isBlank() || blockedUntilSuccess) return null
        return mutex.withLock {
            if (!quota.tryAcquire(clock())) return@withLock null
            val url = TRANSIT_BASE + path
            val response = runCatching {
                http.get(
                    url = url,
                    path = path,
                    query = query,
                    headers = mapOf("apiKey" to apiKey),
                )
            }.getOrNull() ?: return@withLock null
            if (response.status == 401 || response.status == 403 || response.status == 429) {
                blockedUntilSuccess = true
                return@withLock null
            }
            if (response.status != 200) return@withLock null
            response.body
        }
    }
}
