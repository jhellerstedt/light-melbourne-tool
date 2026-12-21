package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.PatternTrip
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitRoute
import com.jhellerstedt.melbourne.gtfs.TransitStop
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.pickDepartures
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class DeparturePickerTest {
    private val flinders = LatLon(-37.8183, 144.9670)
    private val north = TransitStop(1, "n", "North", -37.7730, 144.9410, TransitMode.Train, true)
    private val flindersStop = TransitStop(2, "fss", "Flinders", -37.8183, 144.9670, TransitMode.Train, true)
    private val south = TransitStop(3, "s", "South", -37.8500, 144.9900, TransitMode.Train, true)

    @Test
    fun picksTwoInboundTimesAndHonoursPastMidnight() {
        val inboundTrip = PatternTrip(
            tripIdx = 1,
            routeIdx = 1,
            serviceIdx = 1,
            patternIdx = 1,
            headsign = "City",
            stopIdxs = intArrayOf(1, 2),
            departures = intArrayOf(25 * 3600 + 10 * 60, 25 * 3600 + 20 * 60),
        )
        val laterInbound = inboundTrip.copy(
            tripIdx = 2,
            departures = intArrayOf(25 * 3600 + 40 * 60, 25 * 3600 + 50 * 60),
        )
        val outboundTrip = PatternTrip(
            tripIdx = 3,
            routeIdx = 1,
            serviceIdx = 1,
            patternIdx = 2,
            headsign = "Out",
            stopIdxs = intArrayOf(1, 4),
            departures = intArrayOf(25 * 3600 + 15 * 60, 25 * 3600 + 30 * 60),
        )
        val farther = TransitStop(4, "nn", "Farther", -37.7400, 144.9200, TransitMode.Train, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 2,
            stops = listOf(north, flindersStop, south, farther),
            routes = listOf(TransitRoute(1, "r", "City", "City", TransitMode.Train)),
            services = listOf(weekdayService()),
            trips = listOf(inboundTrip, laterInbound, outboundTrip),
        )
        val picked = pickDepartures(
            store = store,
            stop = north,
            direction = TravelDirection.Inbound,
            date = LocalDate.of(2026, 12, 22),
            time = LocalTime.of(1, 0),
        )
        assertEquals(listOf(10, 40), picked.map { it.minutesUntil })
    }

    @Test
    fun hidesUnclassifiedBusTrips() {
        val stop = TransitStop(1, "b", "Bus stop", -37.9000, 145.2000, TransitMode.Bus, true)
        val next = TransitStop(2, "c", "Next", -37.9001, 145.2001, TransitMode.Bus, true)
        val trip = PatternTrip(
            tripIdx = 1,
            routeIdx = 1,
            serviceIdx = 1,
            patternIdx = 1,
            headsign = "",
            stopIdxs = intArrayOf(1, 2),
            departures = intArrayOf(10 * 3600, 10 * 3600 + 600),
        )
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 99,
            stops = listOf(stop, next),
            routes = listOf(TransitRoute(1, "bus", "999", "Loop", TransitMode.Bus)),
            services = listOf(weekdayService()),
            trips = listOf(trip),
        )
        val inbound = pickDepartures(store, stop, TravelDirection.Inbound, LocalDate.of(2026, 12, 21), LocalTime.of(9, 0))
        val outbound = pickDepartures(store, stop, TravelDirection.Outbound, LocalDate.of(2026, 12, 21), LocalTime.of(9, 0))
        assertEquals(emptyList(), inbound)
        assertEquals(emptyList(), outbound)
    }
}
