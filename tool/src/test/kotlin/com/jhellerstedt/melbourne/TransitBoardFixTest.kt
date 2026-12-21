package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.PatternTrip
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitRoute
import com.jhellerstedt.melbourne.gtfs.TransitStop
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.TripDirection
import com.jhellerstedt.melbourne.gtfs.classifyTripDirection
import com.jhellerstedt.melbourne.gtfs.planModeBoard
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TransitBoardFixTest {
    private val flinders = LatLon(-37.8183, 144.9670)
    private val north = LatLon(-37.7730, 144.9410)
    private val fartherNorth = LatLon(-37.7400, 144.9200)

    @Test
    fun terminusStopIsInboundWhenTheTripApproachedFlinders() {
        val direction = classifyTripDirection(
            stopCoordinates = listOf(fartherNorth, north),
            boardingIndex = 1,
            flinders = flinders,
        )
        assertEquals(TripDirection.Inbound, direction)
    }

    @Test
    fun terminusStopIsOutboundWhenTheTripLeftFlinders() {
        val direction = classifyTripDirection(
            stopCoordinates = listOf(north, fartherNorth),
            boardingIndex = 1,
            flinders = flinders,
        )
        assertEquals(TripDirection.Outbound, direction)
    }

    @Test
    fun inboundTramUsesTheOppositePlatformWhenTheHomeStopOnlyHasOutboundTrips() {
        val outboundStop = TransitStop(1, "out", "Errol St/Victoria St #11", -37.8001, 144.9600, TransitMode.Tram, true)
        val inboundStop = TransitStop(2, "in", "Victoria St/Errol St #11", -37.80015, 144.9600, TransitMode.Tram, true)
        val farther = TransitStop(3, "far", "West Maribyrnong", -37.7400, 144.9200, TransitMode.Tram, true)
        val city = TransitStop(4, "city", "Flinders Street", -37.8183, 144.9670, TransitMode.Tram, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 4,
            stops = listOf(outboundStop, inboundStop, farther, city),
            routes = listOf(TransitRoute(7, "route-57", "57", "West Maribyrnong", TransitMode.Tram)),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 7, 1, 1, "West Maribyrnong", intArrayOf(1, 3), intArrayOf(10 * 3600, 10 * 3600 + 600)),
                PatternTrip(2, 7, 1, 2, "Flinders Street Station", intArrayOf(2, 4), intArrayOf(10 * 3600 + 300, 10 * 3600 + 900)),
            ),
        )
        val board = planModeBoard(
            store = store,
            mode = TransitMode.Tram,
            here = LatLon(-37.8000, 144.9600),
            home = HomePreferences(tramRouteId = "route-57"),
            direction = TravelDirection.Inbound,
            date = LocalDate.of(2026, 12, 21),
            time = LocalTime.of(9, 50),
        )
        assertEquals("in", board.stop?.stopId)
        assertEquals(listOf("15 min", "-"), board.times)
    }

    @Test
    fun inboundBusShowsTimesAtATerminusHomeStop() {
        val previous = TransitStop(1, "prev", "Curzon St/Arden St", -37.8007, 144.9468, TransitMode.Bus, true)
        val terminus = TransitStop(2, "end", "North Melbourne Station/Dryburgh St", -37.8069, 144.9427, TransitMode.Bus, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 99,
            stops = listOf(previous, terminus),
            routes = listOf(TransitRoute(9, "53-241-aus-1", "241", "North Melbourne Station - Yarra Bend Park", TransitMode.Bus)),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 9, 1, 1, "North Melbourne Station", intArrayOf(1, 2), intArrayOf(10 * 3600, 10 * 3600 + 480)),
            ),
        )
        val board = planModeBoard(
            store = store,
            mode = TransitMode.Bus,
            here = LatLon(-37.8069, 144.9427),
            home = HomePreferences(busRouteId = "53-241-aus-1"),
            direction = TravelDirection.Inbound,
            date = LocalDate.of(2026, 12, 21),
            time = LocalTime.of(9, 50),
        )
        assertEquals("end", board.stop?.stopId)
        assertEquals(listOf("18 min", "-"), board.times)
    }
}
