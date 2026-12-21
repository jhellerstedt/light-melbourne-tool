package com.jhellerstedt.melbourne.weather

import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class BomStation(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
)

private val json = Json { ignoreUnknownKeys = true }

fun parseObservationStations(body: String): List<BomStation> {
    return json.parseToJsonElement(body).jsonArray.map { element ->
        val obj = element.jsonObject
        BomStation(
            id = obj.getValue("id").jsonPrimitive.content,
            name = obj.getValue("name").jsonPrimitive.content,
            latitude = obj.getValue("lat").jsonPrimitive.double,
            longitude = obj.getValue("lon").jsonPrimitive.double,
        )
    }
}

fun nearestObservationStation(
    latitude: Double,
    longitude: Double,
    stations: List<BomStation>,
): BomStation? = nearestObservationStations(latitude, longitude, stations).firstOrNull()

fun nearestObservationStations(
    latitude: Double,
    longitude: Double,
    stations: List<BomStation>,
    limit: Int = 3,
): List<BomStation> {
    val here = LatLon(latitude, longitude)
    return stations
        .sortedBy { Geo.distanceMeters(here, LatLon(it.latitude, it.longitude)) }
        .take(limit)
}
