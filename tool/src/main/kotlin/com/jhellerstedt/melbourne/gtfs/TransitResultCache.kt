package com.jhellerstedt.melbourne.gtfs

import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class CachedTransitBoard(
    val trainName: String,
    val trainTimes: List<String>,
    val tramRoute: String,
    val tramStop: String,
    val tramTimes: List<String>,
    val busRoute: String,
    val busStop: String,
    val busTimes: List<String>,
)

private data class CacheEntry(
    val latitude: Double,
    val longitude: Double,
    val direction: String,
    val trainStationId: String?,
    val tramRouteId: String?,
    val busRouteId: String?,
    val board: CachedTransitBoard,
)

class TransitResultCache(
    private val maxEntries: Int = 10,
    private val matchMeters: Double = 80.0,
) {
    private val entries = ArrayDeque<CacheEntry>()

    val size: Int get() = entries.size

    fun put(
        latitude: Double,
        longitude: Double,
        direction: String,
        trainStationId: String?,
        tramRouteId: String?,
        busRouteId: String?,
        board: CachedTransitBoard,
    ) {
        entries.removeAll { entry ->
            matches(entry, latitude, longitude, direction, trainStationId, tramRouteId, busRouteId)
        }
        entries.addFirst(
            CacheEntry(latitude, longitude, direction, trainStationId, tramRouteId, busRouteId, board),
        )
        while (entries.size > maxEntries) {
            entries.removeLast()
        }
    }

    fun get(
        latitude: Double,
        longitude: Double,
        direction: String,
        trainStationId: String?,
        tramRouteId: String?,
        busRouteId: String?,
    ): CachedTransitBoard? {
        val hit = entries.firstOrNull { entry ->
            matches(entry, latitude, longitude, direction, trainStationId, tramRouteId, busRouteId)
        } ?: return null
        entries.remove(hit)
        entries.addFirst(hit)
        return hit.board
    }

    fun encode(): String {
        val json = Json { ignoreUnknownKeys = true }
        return json.encodeToString(
            JsonArray.serializer(),
            buildJsonArray {
                entries.forEach { entry ->
                    add(
                        buildJsonObject {
                            put("lat", entry.latitude)
                            put("lon", entry.longitude)
                            put("direction", entry.direction)
                            put("train", entry.trainStationId)
                            put("tram", entry.tramRouteId)
                            put("bus", entry.busRouteId)
                            put("trainName", entry.board.trainName)
                            put("trainTimes", entry.board.trainTimes.joinToString("|"))
                            put("tramRoute", entry.board.tramRoute)
                            put("tramStop", entry.board.tramStop)
                            put("tramTimes", entry.board.tramTimes.joinToString("|"))
                            put("busRoute", entry.board.busRoute)
                            put("busStop", entry.board.busStop)
                            put("busTimes", entry.board.busTimes.joinToString("|"))
                        },
                    )
                }
            },
        )
    }

    fun decode(body: String?) {
        entries.clear()
        if (body.isNullOrBlank()) return
        val root = runCatching { Json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return
        root.forEach { element ->
            val obj = element.jsonObject
            entries.addLast(
                CacheEntry(
                    latitude = obj.getValue("lat").jsonPrimitive.double,
                    longitude = obj.getValue("lon").jsonPrimitive.double,
                    direction = obj.string("direction") ?: "Inbound",
                    trainStationId = obj.string("train"),
                    tramRouteId = obj.string("tram"),
                    busRouteId = obj.string("bus"),
                    board = CachedTransitBoard(
                        trainName = obj.string("trainName") ?: "—",
                        trainTimes = obj.string("trainTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
                        tramRoute = obj.string("tramRoute") ?: "tram",
                        tramStop = obj.string("tramStop") ?: "—",
                        tramTimes = obj.string("tramTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
                        busRoute = obj.string("busRoute") ?: "bus",
                        busStop = obj.string("busStop") ?: "—",
                        busTimes = obj.string("busTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
                    ),
                ),
            )
        }
        while (entries.size > maxEntries) entries.removeLast()
    }

    private fun matches(
        entry: CacheEntry,
        latitude: Double,
        longitude: Double,
        direction: String,
        trainStationId: String?,
        tramRouteId: String?,
        busRouteId: String?,
    ): Boolean {
        if (entry.direction != direction) return false
        if (entry.trainStationId != trainStationId) return false
        if (entry.tramRouteId != tramRouteId) return false
        if (entry.busRouteId != busRouteId) return false
        return Geo.distanceMeters(
            LatLon(entry.latitude, entry.longitude),
            LatLon(latitude, longitude),
        ) <= matchMeters
    }
}

private fun JsonObject.string(key: String): String? {
    val value = this[key] ?: return null
    if (value is JsonNull) return null
    return value.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
}
