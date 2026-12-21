package com.jhellerstedt.melbourne.transit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private val json = Json { ignoreUnknownKeys = true }

data class NearbyTransitStop(
    val globalStopId: String,
    val rawStopId: String?,
    val routeType: Int?,
    val latitude: Double,
    val longitude: Double,
    val name: String,
)

data class TransitScheduleItem(
    val departureTime: Long,
    val scheduledDepartureTime: Long?,
    val isRealTime: Boolean,
    val isCancelled: Boolean,
    val rtUpdatedAt: Long?,
    val headsign: String,
)

data class TransitRouteDeparture(
    val globalStopId: String,
    val routeShortName: String,
    val routeType: Int?,
    val items: List<TransitScheduleItem>,
)

fun parseNearbyStops(body: String): List<NearbyTransitStop> {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
    val stops = root["stops"] as? JsonArray ?: return emptyList()
    return stops.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val global = obj.string("global_stop_id") ?: return@mapNotNull null
        val lat = obj.double("stop_lat") ?: return@mapNotNull null
        val lon = obj.double("stop_lon") ?: return@mapNotNull null
        NearbyTransitStop(
            globalStopId = global,
            rawStopId = obj.string("raw_stop_id"),
            routeType = obj.int("route_type"),
            latitude = lat,
            longitude = lon,
            name = obj.string("stop_name").orEmpty(),
        )
    }
}

fun parseStopDepartures(body: String): List<TransitRouteDeparture> {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
    val routes = root["route_departures"] as? JsonArray ?: return emptyList()
    return routes.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val stopId = obj.string("global_stop_id") ?: return@mapNotNull null
        val items = mutableListOf<TransitScheduleItem>()
        val merged = obj["merged_itineraries"] as? JsonArray ?: JsonArray(emptyList())
        merged.forEach { itineraryElement ->
            val itinerary = itineraryElement as? JsonObject ?: return@forEach
            val headsigns = mutableMapOf<String, String>()
            (itinerary["itineraries"] as? JsonArray)?.forEach { inner ->
                val innerObj = inner as? JsonObject ?: return@forEach
                val id = innerObj.string("internal_itinerary_id") ?: return@forEach
                headsigns[id] = innerObj.string("headsign")
                    ?: innerObj.string("merged_headsign")
                    ?: innerObj.string("direction_headsign")
                    ?: ""
            }
            (itinerary["schedule_items"] as? JsonArray)?.forEach { itemElement ->
                val item = itemElement as? JsonObject ?: return@forEach
                val departure = item.long("departure_time") ?: return@forEach
                val itineraryId = item.string("internal_itinerary_id")
                items += TransitScheduleItem(
                    departureTime = departure,
                    scheduledDepartureTime = item.long("scheduled_departure_time"),
                    isRealTime = item.bool("is_real_time") ?: false,
                    isCancelled = item.bool("is_cancelled") ?: false,
                    rtUpdatedAt = item.long("rt_updated_at"),
                    headsign = itineraryId?.let { headsigns[it] }.orEmpty(),
                )
            }
        }
        TransitRouteDeparture(
            globalStopId = stopId,
            routeShortName = obj.string("route_short_name").orEmpty(),
            routeType = obj.int("route_type"),
            items = items,
        )
    }
}

private fun JsonObject.string(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull

private fun JsonObject.long(key: String): Long? =
    this[key]?.jsonPrimitive?.longOrNull ?: this[key]?.jsonPrimitive?.doubleOrNull?.toLong()

private fun JsonObject.double(key: String): Double? = this[key]?.jsonPrimitive?.doubleOrNull

private fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull
