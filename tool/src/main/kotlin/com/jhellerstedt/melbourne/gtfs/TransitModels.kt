package com.jhellerstedt.melbourne.gtfs

import com.jhellerstedt.melbourne.geo.LatLon

enum class TransitMode(val code: Int) {
    Train(2),
    Tram(3),
    Bus(4),
    ;

    fun matchesTransitRouteType(routeType: Int?): Boolean {
        if (routeType == null) return true
        return routeType in when (this) {
            Train -> setOf(1, 2)
            Tram -> setOf(0, 5)
            Bus -> setOf(3, 11)
        }
    }
}

data class TransitStop(
    val stopIdx: Int,
    val stopId: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val mode: TransitMode,
    val boardable: Boolean,
) {
    fun latLon(): LatLon = LatLon(latitude, longitude)
}

data class TransitRoute(
    val routeIdx: Int,
    val routeId: String,
    val shortName: String,
    val longName: String,
    val mode: TransitMode,
)

data class PatternTrip(
    val tripIdx: Int,
    val routeIdx: Int,
    val serviceIdx: Int,
    val patternIdx: Int,
    val headsign: String,
    val stopIdxs: IntArray,
    val departures: IntArray,
)

data class UpcomingDeparture(
    val minutesUntil: Int,
    val departureSeconds: Int,
    val trip: PatternTrip,
    val direction: TripDirection,
)

data class ModeBoard(
    val mode: TransitMode,
    val stop: TransitStop?,
    val routeLabel: String?,
    val times: List<String>,
    val lineLabel: String? = null,
)

interface TransitStore {
    val flinders: LatLon
    val flindersStopIdx: Int
    fun boardableStops(mode: TransitMode): List<TransitStop>
    fun stop(stopIdx: Int): TransitStop
    fun routes(mode: TransitMode): List<TransitRoute>
    fun route(routeIdx: Int): TransitRoute
    fun service(serviceIdx: Int): GtfsService
    fun tripsServing(stopIdx: Int): List<PatternTrip>
    fun stopsForRoute(routeIdx: Int): Set<Int>
    fun routesForStation(stopIdx: Int): Set<Int>
    fun stationsOnSharedRoutes(stopIdx: Int): Set<Int>
}
