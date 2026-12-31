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
import kotlinx.serialization.json.longOrNull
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
    val trainLine: String = "",
    val trainDestination: String = "",
    val tramPlace: String = "",
    val busPlace: String = "",
)

private data class CacheEntry(
    val latitude: Double,
    val longitude: Double,
    val trainStationId: String?,
    val tramRouteId: String?,
    val busRouteId: String?,
    val inbound: CachedTransitBoard?,
    val outbound: CachedTransitBoard?,
    val realtimeFetchedAtMillis: Long? = null,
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
        realtimeFetchedAtMillis: Long? = null,
    ) {
        val existing = entries.firstOrNull { entry ->
            matchesLocation(entry, latitude, longitude, trainStationId, tramRouteId, busRouteId)
        }
        entries.remove(existing)
        val inbound = if (direction == TravelDirection.Outbound.name) existing?.inbound else board
        val outbound = if (direction == TravelDirection.Outbound.name) board else existing?.outbound
        entries.addFirst(
            CacheEntry(
                latitude,
                longitude,
                trainStationId,
                tramRouteId,
                busRouteId,
                inbound,
                outbound,
                realtimeFetchedAtMillis ?: existing?.realtimeFetchedAtMillis,
            ),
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
            matchesLocation(entry, latitude, longitude, trainStationId, tramRouteId, busRouteId)
        } ?: return null
        entries.remove(hit)
        entries.addFirst(hit)
        return if (direction == TravelDirection.Outbound.name) hit.outbound else hit.inbound
    }

    fun realtimeFetchedAt(
        latitude: Double,
        longitude: Double,
        trainStationId: String?,
        tramRouteId: String?,
        busRouteId: String?,
    ): Long? {
        return entries.firstOrNull { entry ->
            matchesLocation(entry, latitude, longitude, trainStationId, tramRouteId, busRouteId)
        }?.realtimeFetchedAtMillis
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
                            put("train", entry.trainStationId)
                            put("tram", entry.tramRouteId)
                            put("bus", entry.busRouteId)
                            entry.realtimeFetchedAtMillis?.let { put("rtAt", it) }
                            entry.inbound?.let { putBoard("in", it) }
                            entry.outbound?.let { putBoard("out", it) }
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
            val inbound = obj.readBoard("in") ?: obj.readLegacyBoard("Inbound")
            val outbound = obj.readBoard("out") ?: obj.readLegacyBoard("Outbound")
            entries.addLast(
                CacheEntry(
                    latitude = obj.getValue("lat").jsonPrimitive.double,
                    longitude = obj.getValue("lon").jsonPrimitive.double,
                    trainStationId = obj.string("train"),
                    tramRouteId = obj.string("tram"),
                    busRouteId = obj.string("bus"),
                    inbound = inbound,
                    outbound = outbound,
                    realtimeFetchedAtMillis = obj["rtAt"]?.jsonPrimitive?.longOrNull,
                ),
            )
        }
        while (entries.size > maxEntries) entries.removeLast()
    }

    private fun matchesLocation(
        entry: CacheEntry,
        latitude: Double,
        longitude: Double,
        trainStationId: String?,
        tramRouteId: String?,
        busRouteId: String?,
    ): Boolean {
        if (entry.trainStationId != trainStationId) return false
        if (entry.tramRouteId != tramRouteId) return false
        if (entry.busRouteId != busRouteId) return false
        return Geo.distanceMeters(
            LatLon(entry.latitude, entry.longitude),
            LatLon(latitude, longitude),
        ) <= matchMeters
    }
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putBoard(prefix: String, board: CachedTransitBoard) {
    put("${prefix}TrainName", board.trainName)
    put("${prefix}TrainLine", board.trainLine)
    put("${prefix}TrainDestination", board.trainDestination)
    put("${prefix}TrainTimes", board.trainTimes.joinToString("|"))
    put("${prefix}TramRoute", board.tramRoute)
    put("${prefix}TramStop", board.tramStop)
    put("${prefix}TramPlace", board.tramPlace)
    put("${prefix}TramTimes", board.tramTimes.joinToString("|"))
    put("${prefix}BusRoute", board.busRoute)
    put("${prefix}BusStop", board.busStop)
    put("${prefix}BusPlace", board.busPlace)
    put("${prefix}BusTimes", board.busTimes.joinToString("|"))
}

private fun JsonObject.readBoard(prefix: String): CachedTransitBoard? {
    val trainName = string("${prefix}TrainName") ?: return null
    return CachedTransitBoard(
        trainName = trainName,
        trainLine = string("${prefix}TrainLine").orEmpty(),
        trainDestination = string("${prefix}TrainDestination").orEmpty(),
        trainTimes = string("${prefix}TrainTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
        tramRoute = string("${prefix}TramRoute") ?: "tram",
        tramStop = string("${prefix}TramStop") ?: "—",
        tramPlace = string("${prefix}TramPlace").orEmpty(),
        tramTimes = string("${prefix}TramTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
        busRoute = string("${prefix}BusRoute") ?: "bus",
        busStop = string("${prefix}BusStop") ?: "—",
        busPlace = string("${prefix}BusPlace").orEmpty(),
        busTimes = string("${prefix}BusTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
    )
}

private fun JsonObject.readLegacyBoard(direction: String): CachedTransitBoard? {
    if (string("direction") != direction) return null
    val trainName = string("trainName") ?: return null
    return CachedTransitBoard(
        trainName = trainName,
        trainTimes = string("trainTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
        tramRoute = string("tramRoute") ?: "tram",
        tramStop = string("tramStop") ?: "—",
        tramTimes = string("tramTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
        busRoute = string("busRoute") ?: "bus",
        busStop = string("busStop") ?: "—",
        busTimes = string("busTimes").orEmpty().split("|").ifEmpty { listOf("-", "-") },
    )
}

private fun JsonObject.string(key: String): String? {
    val value = this[key] ?: return null
    if (value is JsonNull) return null
    return value.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
}
