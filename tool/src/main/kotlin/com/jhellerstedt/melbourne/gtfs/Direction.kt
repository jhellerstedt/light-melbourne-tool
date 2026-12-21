package com.jhellerstedt.melbourne.gtfs

import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon

enum class TravelDirection {
    Inbound,
    Outbound,
}

enum class TripDirection {
    Inbound,
    Outbound,
    Unclassified,
}

private const val DISTANCE_EPSILON_M = 25.0

fun classifyTripDirection(
    stopCoordinates: List<LatLon>,
    boardingIndex: Int,
    flinders: LatLon,
    flindersStopIndexes: Set<Int> = emptySet(),
    stopIndexes: List<Int> = emptyList(),
): TripDirection {
    if (boardingIndex !in stopCoordinates.indices) return TripDirection.Unclassified
    val boardingIsFlinders = stopIndexes.getOrNull(boardingIndex) in flindersStopIndexes ||
        Geo.distanceMeters(stopCoordinates[boardingIndex], flinders) <= 80.0
    if (boardingIsFlinders) return TripDirection.Outbound

    val boardDistance = Geo.distanceMeters(stopCoordinates[boardingIndex], flinders)
    val later = stopCoordinates.drop(boardingIndex + 1)
    if (later.isEmpty()) {
        if (boardingIndex == 0) return TripDirection.Unclassified
        val previousDistance = Geo.distanceMeters(stopCoordinates[boardingIndex - 1], flinders)
        return when {
            boardDistance < previousDistance - DISTANCE_EPSILON_M -> TripDirection.Inbound
            boardDistance > previousDistance + DISTANCE_EPSILON_M -> TripDirection.Outbound
            else -> TripDirection.Unclassified
        }
    }

    val laterIndexes = if (stopIndexes.size == stopCoordinates.size) {
        stopIndexes.drop(boardingIndex + 1)
    } else {
        emptyList()
    }
    val callsFlindersLater = laterIndexes.any { it in flindersStopIndexes } ||
        later.any { Geo.distanceMeters(it, flinders) <= 80.0 }
    val laterDistances = later.map { Geo.distanceMeters(it, flinders) }
    val approaches = callsFlindersLater || laterDistances.any { it < boardDistance - DISTANCE_EPSILON_M }
    val leaves = laterDistances.any { it > boardDistance + DISTANCE_EPSILON_M }

    return when {
        approaches -> TripDirection.Inbound
        leaves -> TripDirection.Outbound
        else -> TripDirection.Unclassified
    }
}

fun TripDirection.matches(direction: TravelDirection): Boolean = when (this) {
    TripDirection.Inbound -> direction == TravelDirection.Inbound
    TripDirection.Outbound -> direction == TravelDirection.Outbound
    TripDirection.Unclassified -> false
}
