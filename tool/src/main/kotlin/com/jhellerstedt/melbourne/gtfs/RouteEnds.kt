package com.jhellerstedt.melbourne.gtfs

import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon

data class RouteEnds(
    val inboundName: String,
    val outboundName: String,
    val inbound: LatLon,
    val outbound: LatLon,
)

private val routeEndsCache = mutableMapOf<String, RouteEnds?>()

fun routeEnds(
    store: TransitStore,
    routeIdx: Int,
    home: HomePreferences,
): RouteEnds? {
    val key = "${System.identityHashCode(store)}|$routeIdx|${home.trainStationId.orEmpty()}"
    if (routeEndsCache.containsKey(key)) return routeEndsCache[key]
    val computed = computeRouteEnds(store, routeIdx, home)
    routeEndsCache[key] = computed
    return computed
}

private fun computeRouteEnds(
    store: TransitStore,
    routeIdx: Int,
    home: HomePreferences,
): RouteEnds? {
    val names = parseRouteEndNames(store.route(routeIdx).longName) ?: return null
    val stops = store.stopsForRoute(routeIdx).map { store.stop(it) }
    if (stops.size < 2) return null
    val first = matchEndStop(stops, names.first) 
    val second = matchEndStop(stops, names.second)
    val firstStop = first ?: stops.maxByOrNull { stop ->
        Geo.distanceMeters(stop.latLon(), (second ?: stops.first()).latLon())
    } ?: return null
    val secondStop = second ?: stops.maxByOrNull { stop ->
        Geo.distanceMeters(stop.latLon(), firstStop.latLon())
    } ?: return null
    if (Geo.distanceMeters(firstStop.latLon(), secondStop.latLon()) < 80.0) return null

    val homePoint = homeAnchor(store, home)
    val firstInbound = isInboundEnd(firstStop.latLon(), secondStop.latLon(), homePoint, store.flinders)
    return if (firstInbound) {
        RouteEnds(names.first, names.second, firstStop.latLon(), secondStop.latLon())
    } else {
        RouteEnds(names.second, names.first, secondStop.latLon(), firstStop.latLon())
    }
}

private val tripDirectionCache = mutableMapOf<String, TripDirection>()

fun classifyRouteEndDirection(
    store: TransitStore,
    trip: PatternTrip,
    home: HomePreferences,
): TripDirection {
    val key = "${System.identityHashCode(store)}|${trip.tripIdx}|${home.trainStationId.orEmpty()}"
    tripDirectionCache[key]?.let { return it }
    val ends = routeEnds(store, trip.routeIdx, home) ?: return TripDirection.Unclassified
    val destination = store.stop(trip.stopIdxs.last()).latLon()
    val toInbound = Geo.distanceMeters(destination, ends.inbound)
    val toOutbound = Geo.distanceMeters(destination, ends.outbound)
    val direction = when {
        toInbound + 25.0 < toOutbound -> TripDirection.Inbound
        toOutbound + 25.0 < toInbound -> TripDirection.Outbound
        else -> TripDirection.Unclassified
    }
    tripDirectionCache[key] = direction
    return direction
}

fun routeTitle(store: TransitStore, mode: TransitMode, routeIdx: Int): String {
    val route = store.route(routeIdx)
    val short = route.shortName.ifBlank { route.longName }
    val suffix = if (mode == TransitMode.Tram) "tram" else "bus"
    return "$short $suffix"
}

fun destinationName(
    store: TransitStore,
    routeIdx: Int,
    home: HomePreferences,
    direction: TravelDirection,
): String? {
    val ends = routeEnds(store, routeIdx, home) ?: return null
    return if (direction == TravelDirection.Inbound) ends.inboundName else ends.outboundName
}

fun trainLineName(route: TransitRoute): String {
    if (route.shortName == "Replacement Bus" && route.longName.isNotBlank()) return route.longName
    return route.longName.ifBlank { route.shortName }
}

fun trainDestinationName(lineLabel: String?, direction: TravelDirection): String {
    if (lineLabel.isNullOrBlank()) return ""
    if (direction == TravelDirection.Inbound) return "Flinders Street"
    return lineLabel.removeSuffix(" Line").trim()
}

internal fun parseRouteEndNames(longName: String): Pair<String, String>? {
    val separators = listOf(" - ", " – ", " to ")
    for (separator in separators) {
        val index = longName.indexOf(separator)
        if (index <= 0) continue
        val first = longName.substring(0, index).trim()
        val second = longName.substring(index + separator.length).substringBefore(" via ").trim()
        if (first.isNotEmpty() && second.isNotEmpty() && !first.equals(second, ignoreCase = true)) {
            return first to second
        }
    }
    return null
}

private fun matchEndStop(stops: List<TransitStop>, endName: String): TransitStop? {
    val needle = endName.lowercase()
    return stops.firstOrNull { it.name.lowercase().startsWith(needle) }
        ?: stops.firstOrNull { needle in it.name.lowercase() }
}

private fun homeAnchor(store: TransitStore, home: HomePreferences): LatLon? {
    val stationId = home.trainStationId ?: return null
    return store.boardableStops(TransitMode.Train).firstOrNull { it.stopId == stationId }?.latLon()
}

private fun isInboundEnd(
    candidate: LatLon,
    other: LatLon,
    home: LatLon?,
    flinders: LatLon,
): Boolean {
    fun score(point: LatLon): Double {
        val toFlinders = Geo.distanceMeters(point, flinders)
        val toHome = home?.let { Geo.distanceMeters(point, it) }
        return if (toHome != null) minOf(toHome, toFlinders) else toFlinders
    }
    return score(candidate) <= score(other)
}
