package com.jhellerstedt.melbourne.transit

import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.TransitStop
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val COORDINATE_MATCH_METERS = 80.0

data class StopIdMap(
    val ids: Map<String, String>,
) {
    fun globalId(rawStopId: String): String? = ids[rawStopId]

    fun plus(rawStopId: String, globalStopId: String): StopIdMap =
        StopIdMap(ids + (rawStopId to globalStopId))

    fun encode(): String {
        val json = Json { ignoreUnknownKeys = true }
        return json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                ids.forEach { (raw, global) -> put(raw, global) }
            },
        )
    }

    companion object {
        fun decode(body: String?): StopIdMap {
            if (body.isNullOrBlank()) return StopIdMap(emptyMap())
            val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return StopIdMap(emptyMap())
            val ids = obj.mapNotNull { (raw, value) ->
                val global = value.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                raw to global
            }.toMap()
            return StopIdMap(ids)
        }
    }
}

object TransitStopMapper {
    fun map(stop: TransitStop, nearby: List<NearbyTransitStop>): String? {
        nearby.firstOrNull { candidate ->
            candidate.rawStopId == stop.stopId &&
                (candidate.routeType == null || candidate.routeType == stop.mode.code)
        }?.let { return it.globalStopId }

        return nearby
            .filter { candidate ->
                candidate.routeType == null || candidate.routeType == stop.mode.code
            }
            .map { candidate ->
                candidate to Geo.distanceMeters(
                    LatLon(stop.latitude, stop.longitude),
                    LatLon(candidate.latitude, candidate.longitude),
                )
            }
            .filter { it.second <= COORDINATE_MATCH_METERS }
            .minByOrNull { it.second }
            ?.first
            ?.globalStopId
    }
}
