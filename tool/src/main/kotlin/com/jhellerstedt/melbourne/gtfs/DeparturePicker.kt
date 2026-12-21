package com.jhellerstedt.melbourne.gtfs

import java.time.LocalDate
import java.time.LocalTime

fun pickDepartures(
    store: TransitStore,
    stop: TransitStop,
    direction: TravelDirection,
    date: LocalDate,
    time: LocalTime,
    limit: Int = 2,
    home: HomePreferences = HomePreferences(),
    routeIdx: Int? = null,
): List<UpcomingDeparture> {
    val nowSeconds = time.toSecondOfDay()
    val yesterday = date.minusDays(1)
    val found = mutableListOf<UpcomingDeparture>()

    for (trip in store.tripsServing(stop.stopIdx)) {
        if (routeIdx != null && trip.routeIdx != routeIdx) continue
        val boardingIndex = trip.stopIdxs.indexOf(stop.stopIdx)
        if (boardingIndex < 0) continue
        val tripDirection = classifyDepartureDirection(store, stop, trip, boardingIndex, home)
        if (!tripDirection.matches(direction)) continue

        val departureSeconds = trip.departures[boardingIndex]
        val service = store.service(trip.serviceIdx)
        val minutes = minutesUntilDeparture(
            departureSeconds = departureSeconds,
            nowSeconds = nowSeconds,
            serviceActiveToday = service.isActiveOn(date),
            serviceActiveYesterday = service.isActiveOn(yesterday),
        )
        for (value in minutes) {
            found += UpcomingDeparture(
                minutesUntil = value,
                departureSeconds = departureSeconds,
                trip = trip,
                direction = tripDirection,
            )
        }
    }

    return found.sortedBy { it.minutesUntil }.take(limit)
}

private fun classifyDepartureDirection(
    store: TransitStore,
    stop: TransitStop,
    trip: PatternTrip,
    boardingIndex: Int,
    home: HomePreferences,
): TripDirection {
    if (stop.mode != TransitMode.Train) {
        val endsDirection = classifyRouteEndDirection(store, trip, home)
        if (endsDirection != TripDirection.Unclassified) return endsDirection
    }
    val coords = trip.stopIdxs.map { store.stop(it).latLon() }
    return classifyTripDirection(
        stopCoordinates = coords,
        boardingIndex = boardingIndex,
        flinders = store.flinders,
        flindersStopIndexes = setOf(store.flindersStopIdx),
        stopIndexes = trip.stopIdxs.toList(),
    )
}

fun minutesUntilDeparture(
    departureSeconds: Int,
    nowSeconds: Int,
    serviceActiveToday: Boolean,
    serviceActiveYesterday: Boolean,
): List<Int> {
    val minutes = mutableListOf<Int>()
    if (serviceActiveToday && departureSeconds >= nowSeconds) {
        minutes += ((departureSeconds - nowSeconds) / 60)
    }
    if (serviceActiveYesterday && departureSeconds >= 24 * 3600) {
        val afterMidnight = departureSeconds - 24 * 3600
        if (afterMidnight >= nowSeconds) {
            minutes += ((afterMidnight - nowSeconds) / 60)
        }
    }
    return minutes
}

fun formatDepartureMinutes(minutes: Int?): String = when (minutes) {
    null -> "-"
    0 -> "0 min"
    else -> "$minutes min"
}
