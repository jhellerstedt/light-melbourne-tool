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
): List<UpcomingDeparture> {
    val nowSeconds = time.toSecondOfDay()
    val yesterday = date.minusDays(1)
    val found = mutableListOf<UpcomingDeparture>()

    for (trip in store.tripsServing(stop.stopIdx)) {
        val boardingIndex = trip.stopIdxs.indexOf(stop.stopIdx)
        if (boardingIndex < 0) continue
        val coords = trip.stopIdxs.map { store.stop(it).latLon() }
        val tripDirection = classifyTripDirection(
            stopCoordinates = coords,
            boardingIndex = boardingIndex,
            flinders = store.flinders,
            flindersStopIndexes = setOf(store.flindersStopIdx),
            stopIndexes = trip.stopIdxs.toList(),
        )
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
