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
    val sharedStations = store.stationsOnSharedRoutes(homeStop.stopIdx)
    if (sharedStations.isEmpty()) return emptyList()
    return store.boardableStops(TransitMode.Train)
        .filter { stop -> stop.stopIdx in sharedStations }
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
    val boarded = stopWithDepartures(store, mode, here, home, chosen, direction, date, time)
    val departures = boarded.second
    val times = listOf(
        formatDepartureMinutes(departures.getOrNull(0)?.minutesUntil),
        formatDepartureMinutes(departures.getOrNull(1)?.minutesUntil),
    )
    val routeIdx = departures.firstOrNull()?.trip?.routeIdx
        ?: preferredRouteIdx(store, mode, boarded.first, home)
    val routeLabel = when (mode) {
        TransitMode.Train -> null
        TransitMode.Tram, TransitMode.Bus -> routeIdx?.let { idx -> routeTitle(store, mode, idx) }
    }
    val lineLabel = when (mode) {
        TransitMode.Train -> routeIdx?.let { idx -> trainLineName(store.route(idx)) }
        TransitMode.Tram, TransitMode.Bus -> routeIdx?.let { idx ->
            destinationName(store, idx, home, direction)
        }
    }
    return ModeBoard(
        mode = mode,
        stop = boarded.first,
        routeLabel = routeLabel,
        times = times,
        lineLabel = lineLabel,
    )
}

private fun stopWithDepartures(
    store: TransitStore,
    mode: TransitMode,
    here: LatLon,
    home: HomePreferences,
    chosen: RankedStop,
    direction: TravelDirection,
    date: LocalDate,
    time: LocalTime,
): Pair<TransitStop, List<UpcomingDeparture>> {
    val chosenRouteIdx = routeFilterIdx(store, mode, chosen.stop, home)
    val first = pickDepartures(store, chosen.stop, direction, date, time, limit = 2, home = home, routeIdx = chosenRouteIdx)
    if (first.isNotEmpty()) return chosen.stop to first

    val nearest = nearestBoardableStop(store, mode, here) ?: chosen
    val homeCandidates = when (mode) {
        TransitMode.Train -> trainHomeCandidates(store, here, home.trainStationId)
        TransitMode.Tram -> routeHomeCandidates(store, TransitMode.Tram, here, home.tramRouteId)
        TransitMode.Bus -> routeHomeCandidates(store, TransitMode.Bus, here, home.busRouteId)
    }
    val nearby = store.boardableStops(mode)
        .map { RankedStop(it, Geo.distanceMeters(here, it.latLon())) }
        .filter { candidate ->
            candidate.stop.stopIdx != chosen.stop.stopIdx &&
                Geo.distanceMeters(chosen.stop.latLon(), candidate.stop.latLon()) <= OPPOSITE_PLATFORM_METERS
        }
    val alternatives = (homeCandidates.filter {
        it.distanceMeters <= nearest.distanceMeters + HOME_ROUTE_RADIUS_METERS
    } + nearby)
        .distinctBy { it.stop.stopIdx }
        .filter { it.stop.stopIdx != chosen.stop.stopIdx }
        .sortedBy { it.distanceMeters }

    var bestStop: TransitStop? = null
    var bestDepartures: List<UpcomingDeparture> = emptyList()
    for (candidate in alternatives) {
        val departures = pickDepartures(
            store,
            candidate.stop,
            direction,
            date,
            time,
            limit = 2,
            home = home,
            routeIdx = routeFilterIdx(store, mode, candidate.stop, home),
        )
        if (departures.isEmpty()) continue
        val bestMinutes = bestDepartures.firstOrNull()?.minutesUntil
        if (bestMinutes == null || departures.first().minutesUntil < bestMinutes) {
            bestStop = candidate.stop
            bestDepartures = departures
        }
    }
    if (bestStop != null) return bestStop to bestDepartures
    return chosen.stop to first
}

private const val OPPOSITE_PLATFORM_METERS = 120.0

private fun routeFilterIdx(
    store: TransitStore,
    mode: TransitMode,
    stop: TransitStop,
    home: HomePreferences,
): Int? {
    if (mode == TransitMode.Train) return null
    return preferredRouteIdx(store, mode, stop, home)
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

fun boardPlaceName(mode: TransitMode, stop: TransitStop?): String {
    if (stop == null) return ""
    return when (mode) {
        TransitMode.Train -> ""
        TransitMode.Tram, TransitMode.Bus -> stop.name.trim()
    }
}
