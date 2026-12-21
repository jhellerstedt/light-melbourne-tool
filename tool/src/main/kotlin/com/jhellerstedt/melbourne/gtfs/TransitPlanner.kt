package com.jhellerstedt.melbourne.gtfs

import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon
import java.time.LocalDate
import java.time.LocalTime

data class HomePreferences(
    val trainStationId: String? = null,
    val tramRouteId: String? = null,
    val busRouteId: String? = null,
)

fun nearestBoardableStop(
    store: TransitStore,
    mode: TransitMode,
    here: LatLon,
): RankedStop? {
    return store.boardableStops(mode)
        .map { RankedStop(it, Geo.distanceMeters(here, it.latLon())) }
        .minByOrNull { it.distanceMeters }
}

fun chooseStop(
    store: TransitStore,
    mode: TransitMode,
    here: LatLon,
    home: HomePreferences,
): RankedStop? {
    val nearest = nearestBoardableStop(store, mode, here) ?: return null
    val homeCandidates = when (mode) {
        TransitMode.Train -> trainHomeCandidates(store, here, home.trainStationId)
        TransitMode.Tram -> routeHomeCandidates(store, TransitMode.Tram, here, home.tramRouteId)
        TransitMode.Bus -> routeHomeCandidates(store, TransitMode.Bus, here, home.busRouteId)
    }
    if (homeCandidates.isEmpty()) return nearest
    return preferHomeStop(nearest, homeCandidates)
}

private fun trainHomeCandidates(
    store: TransitStore,
    here: LatLon,
    homeStationId: String?,
): List<RankedStop> {
    if (homeStationId.isNullOrBlank()) return emptyList()
    val homeStop = store.boardableStops(TransitMode.Train).firstOrNull { it.stopId == homeStationId }
        ?: return emptyList()
    val homeRoutes = store.routesForStation(homeStop.stopIdx)
    if (homeRoutes.isEmpty()) return emptyList()
    return store.boardableStops(TransitMode.Train)
        .filter { stop -> store.routesForStation(stop.stopIdx).any { it in homeRoutes } }
        .map { RankedStop(it, Geo.distanceMeters(here, it.latLon())) }
}

private fun routeHomeCandidates(
    store: TransitStore,
    mode: TransitMode,
    here: LatLon,
    homeRouteId: String?,
): List<RankedStop> {
    if (homeRouteId.isNullOrBlank()) return emptyList()
    val route = store.routes(mode).firstOrNull { it.routeId == homeRouteId } ?: return emptyList()
    val stopIdxs = store.stopsForRoute(route.routeIdx)
    return store.boardableStops(mode)
        .filter { it.stopIdx in stopIdxs }
        .map { RankedStop(it, Geo.distanceMeters(here, it.latLon())) }
}

fun planModeBoard(
    store: TransitStore,
    mode: TransitMode,
    here: LatLon,
    home: HomePreferences,
    direction: TravelDirection,
    date: LocalDate,
    time: LocalTime,
): ModeBoard {
    val chosen = chooseStop(store, mode, here, home)
        ?: return ModeBoard(mode, null, null, listOf("-", "-"))
    val departures = pickDepartures(store, chosen.stop, direction, date, time, limit = 2)
    val times = listOf(
        formatDepartureMinutes(departures.getOrNull(0)?.minutesUntil),
        formatDepartureMinutes(departures.getOrNull(1)?.minutesUntil),
    )
    val routeLabel = when (mode) {
        TransitMode.Train -> null
        TransitMode.Tram, TransitMode.Bus -> {
            val routeIdx = departures.firstOrNull()?.trip?.routeIdx
                ?: preferredRouteIdx(store, mode, chosen.stop, home)
            routeIdx?.let { idx ->
                val route = store.route(idx)
                val short = route.shortName.ifBlank { route.longName }
                val suffix = if (mode == TransitMode.Tram) "tram" else "bus"
                "$short $suffix"
            }
        }
    }
    return ModeBoard(
        mode = mode,
        stop = chosen.stop,
        routeLabel = routeLabel,
        times = times,
    )
}

private fun preferredRouteIdx(
    store: TransitStore,
    mode: TransitMode,
    stop: TransitStop,
    home: HomePreferences,
): Int? {
    val homeRouteId = when (mode) {
        TransitMode.Tram -> home.tramRouteId
        TransitMode.Bus -> home.busRouteId
        TransitMode.Train -> null
    }
    if (!homeRouteId.isNullOrBlank()) {
        val homeRoute = store.routes(mode).firstOrNull { it.routeId == homeRouteId }
        if (homeRoute != null && stop.stopIdx in store.stopsForRoute(homeRoute.routeIdx)) {
            return homeRoute.routeIdx
        }
    }
    return store.tripsServing(stop.stopIdx).firstOrNull()?.routeIdx
}

fun displayStopName(stop: TransitStop): String {
    return stop.name
        .removeSuffix(" Railway Station")
        .removeSuffix(" Station")
        .trim()
}
