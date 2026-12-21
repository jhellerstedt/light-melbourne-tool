package com.jhellerstedt.melbourne.gtfs

const val HOME_ROUTE_RADIUS_METERS = 400.0

data class RankedStop(
    val stop: TransitStop,
    val distanceMeters: Double,
)

fun preferHomeStop(
    nearest: RankedStop,
    homeCandidates: List<RankedStop>,
    radiusMeters: Double = HOME_ROUTE_RADIUS_METERS,
): RankedStop {
    val eligible = homeCandidates
        .filter { it.distanceMeters <= nearest.distanceMeters + radiusMeters }
        .minByOrNull { it.distanceMeters }
    return eligible ?: nearest
}
