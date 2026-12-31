package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.PatternTrip
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitRoute
import com.jhellerstedt.melbourne.gtfs.TransitStop
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.planModeBoard
import com.jhellerstedt.melbourne.gtfs.trainDestinationName
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class DestinationDisplayTest {
    private val flinders = LatLon(-37.8183, 144.9670)
    private val date = LocalDate.of(2026, 12, 21)
    private val time = LocalTime.of(9, 50)

    @Test
    fun inboundBusShowsTheEndCloserToHome() {
        val board = planModeBoard(
            store = bus241Store(),
            mode = TransitMode.Bus,
            here = LatLon(-37.8007, 144.9468),
            home = HomePreferences(trainStationId = "nme", busRouteId = "53-241-aus-1"),
            direction = TravelDirection.Inbound,
            date = date,
            time = time,
        )
        assertEquals("241 bus", board.routeLabel)
        assertEquals("North Melbourne Station", board.lineLabel)
        assertEquals("Curzon St/Arden St", board.stop?.name)
        assertEquals("Curzon St/Arden St", com.jhellerstedt.melbourne.gtfs.boardPlaceName(board.mode, board.stop))
        assertEquals(listOf("20 min", "-"), board.times)
    }

    @Test
    fun outboundBusShowsTheOtherEnd() {
        val board = planModeBoard(
            store = bus241Store(),
            mode = TransitMode.Bus,
            here = LatLon(-37.8007, 144.9468),
            home = HomePreferences(trainStationId = "nme", busRouteId = "53-241-aus-1"),
            direction = TravelDirection.Outbound,
            date = date,
            time = time,
        )
        assertEquals("241 bus", board.routeLabel)
        assertEquals("Yarra Bend Park", board.lineLabel)
        assertEquals("Curzon St/Arden St", board.stop?.name)
        assertEquals(listOf("30 min", "-"), board.times)
    }

    @Test
    fun inboundTramShowsTheEndCloserToFlindersWhenHomeIsUnset() {
        val board = planModeBoard(
            store = tram57Store(),
            mode = TransitMode.Tram,
            here = LatLon(-37.8001, 144.9600),
            home = HomePreferences(tramRouteId = "route-57"),
            direction = TravelDirection.Inbound,
            date = date,
            time = time,
        )
        assertEquals("57 tram", board.routeLabel)
        assertEquals("Flinders Street Station", board.lineLabel)
        assertEquals("Victoria St/Errol St #11", board.stop?.name)
        assertEquals("Victoria St/Errol St #11", com.jhellerstedt.melbourne.gtfs.boardPlaceName(board.mode, board.stop))
        assertEquals(listOf("15 min", "-"), board.times)
    }

    @Test
    fun outboundTramShowsTheFarEnd() {
        val board = planModeBoard(
            store = tram57Store(),
            mode = TransitMode.Tram,
            here = LatLon(-37.8001, 144.9600),
            home = HomePreferences(tramRouteId = "route-57"),
            direction = TravelDirection.Outbound,
            date = date,
            time = time,
        )
        assertEquals("57 tram", board.routeLabel)
        assertEquals("West Maribyrnong", board.lineLabel)
        assertEquals("Errol St/Victoria St #11", board.stop?.name)
        assertEquals(listOf("12 min", "-"), board.times)
    }

    @Test
    fun inboundTramSkipsANearbyStopWhoseOnlyInboundTripIsHoursAway() {
        val silent = TransitStop(1, "silent", "Abbotsford St/Queensberry St #14", -37.80266, 144.94580, TransitMode.Tram, true)
        val outbound = TransitStop(2, "out", "Abbotsford St/Queensberry St #14", -37.80274, 144.94723, TransitMode.Tram, true)
        val inbound = TransitStop(3, "in", "Abbotsford St/Queensberry St #14", -37.80276, 144.94694, TransitMode.Tram, true)
        val west = TransitStop(4, "west", "Central Park Ave/Cordite Ave #49", -37.7689, 144.8780, TransitMode.Tram, true)
        val city = TransitStop(5, "city", "Flinders Street Station/Elizabeth St #1", -37.8177, 144.9648, TransitMode.Tram, true)
        val melrose = TransitStop(6, "melrose", "Melrose St/Flemington Rd #20", -37.7904, 144.9435, TransitMode.Tram, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 5,
            stops = listOf(silent, outbound, inbound, west, city, melrose),
            routes = listOf(TransitRoute(7, "route-57", "57", "West Maribyrnong - Flinders Street Station", TransitMode.Tram)),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 7, 1, 1, "Melrose Street - Stop 20", intArrayOf(2, 6), intArrayOf(13 * 3600 + 24 * 60, 13 * 3600 + 40 * 60)),
                PatternTrip(2, 7, 1, 2, "West Maribyrnong", intArrayOf(2, 4), intArrayOf(10 * 3600, 10 * 3600 + 600)),
                PatternTrip(3, 7, 1, 3, "Flinders Street Station", intArrayOf(3, 5), intArrayOf(10 * 3600 + 120, 10 * 3600 + 720)),
            ),
        )
        val board = planModeBoard(
            store = store,
            mode = TransitMode.Tram,
            here = LatLon(-37.80356, 144.94590),
            home = HomePreferences(tramRouteId = "route-57"),
            direction = TravelDirection.Inbound,
            date = date,
            time = time,
        )
        assertEquals("in", board.stop?.stopId)
        assertEquals("Flinders Street Station", board.lineLabel)
        assertEquals(listOf("12 min", "-"), board.times)
    }

    @Test
    fun trainBoardKeepsTheStationNameAndAddsTheLine() {
        val board = planModeBoard(
            store = trainStore(),
            mode = TransitMode.Train,
            here = LatLon(-37.8076, 144.9424),
            home = HomePreferences(trainStationId = "nme"),
            direction = TravelDirection.Inbound,
            date = date,
            time = time,
        )
        assertEquals("North Melbourne", board.stop?.let { com.jhellerstedt.melbourne.gtfs.displayStopName(it) })
        assertEquals("Craigieburn Line", board.lineLabel)
        assertEquals("Flinders Street", trainDestinationName(board.lineLabel, TravelDirection.Inbound))
        assertEquals("", com.jhellerstedt.melbourne.gtfs.boardPlaceName(board.mode, board.stop))
        assertEquals(listOf("10 min", "-"), board.times)
    }

    @Test
    fun outboundTrainDestinationIsTheFarEndOfTheChosenLine() {
        assertEquals("Craigieburn", trainDestinationName("Craigieburn Line", TravelDirection.Outbound))
        assertEquals("", trainDestinationName(null, TravelDirection.Inbound))
    }

    @Test
    fun multiLineStationShowsTheSoonestMatchingDirectionLine() {
        val board = planModeBoard(
            store = multiLineTrainStore(),
            mode = TransitMode.Train,
            here = LatLon(-37.8076, 144.9424),
            home = HomePreferences(trainStationId = "nme"),
            direction = TravelDirection.Inbound,
            date = date,
            time = time,
        )
        assertEquals("Upfield Line", board.lineLabel)
        assertEquals(listOf("5 min", "10 min"), board.times)
        assertEquals("Flinders Street", trainDestinationName(board.lineLabel, TravelDirection.Inbound))
    }

    private fun bus241Store(): MemoryTransitStore {
        val home = TransitStop(1, "nme", "North Melbourne Railway Station", -37.8076, 144.9424, TransitMode.Train, true)
        val northEnd = TransitStop(2, "nbus", "North Melbourne Station/Dryburgh St", -37.8069, 144.9427, TransitMode.Bus, true)
        val mid = TransitStop(3, "mid", "Curzon St/Arden St", -37.8007, 144.9468, TransitMode.Bus, true)
        val yarra = TransitStop(4, "yarra", "Yarra Bend Park/Studley Park Rd", -37.7950, 145.0120, TransitMode.Bus, true)
        return MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 99,
            stops = listOf(home, northEnd, mid, yarra),
            routes = listOf(TransitRoute(9, "53-241-aus-1", "241", "North Melbourne Station - Yarra Bend Park", TransitMode.Bus)),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 9, 1, 1, "North Melbourne Station", intArrayOf(4, 3, 2), intArrayOf(10 * 3600, 10 * 3600 + 600, 10 * 3600 + 1200)),
                PatternTrip(2, 9, 1, 2, "Yarra Bend Park", intArrayOf(2, 3, 4), intArrayOf(10 * 3600, 10 * 3600 + 1200, 10 * 3600 + 1800)),
            ),
        )
    }

    private fun tram57Store(): MemoryTransitStore {
        val west = TransitStop(1, "west", "Central Park Ave/Cordite Ave #49", -37.7400, 144.9200, TransitMode.Tram, true)
        val outboundStop = TransitStop(2, "out", "Errol St/Victoria St #11", -37.8001, 144.9600, TransitMode.Tram, true)
        val inboundStop = TransitStop(3, "in", "Victoria St/Errol St #11", -37.80015, 144.9600, TransitMode.Tram, true)
        val city = TransitStop(4, "city", "Flinders Street Station/Elizabeth St #1", -37.8183, 144.9670, TransitMode.Tram, true)
        return MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 4,
            stops = listOf(west, outboundStop, inboundStop, city),
            routes = listOf(TransitRoute(7, "route-57", "57", "West Maribyrnong - Flinders Street Station", TransitMode.Tram)),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 7, 1, 1, "Flinders Street Station", intArrayOf(3, 4), intArrayOf(10 * 3600 + 300, 10 * 3600 + 900)),
                PatternTrip(2, 7, 1, 2, "West Maribyrnong", intArrayOf(2, 1), intArrayOf(10 * 3600 + 120, 10 * 3600 + 720)),
            ),
        )
    }

    private fun trainStore(): MemoryTransitStore {
        val north = TransitStop(1, "nme", "North Melbourne Railway Station", -37.8076, 144.9424, TransitMode.Train, true)
        val city = TransitStop(2, "fss", "Flinders Street Railway Station", -37.8183, 144.9670, TransitMode.Train, true)
        return MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 2,
            stops = listOf(north, city),
            routes = listOf(TransitRoute(1, "cgb", "Craigieburn", "Craigieburn Line", TransitMode.Train)),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 1, 1, 1, "City", intArrayOf(1, 2), intArrayOf(10 * 3600, 10 * 3600 + 600)),
            ),
        )
    }

    private fun multiLineTrainStore(): MemoryTransitStore {
        val north = TransitStop(1, "nme", "North Melbourne Railway Station", -37.8076, 144.9424, TransitMode.Train, true)
        val city = TransitStop(2, "fss", "Flinders Street Railway Station", -37.8183, 144.9670, TransitMode.Train, true)
        return MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 2,
            stops = listOf(north, city),
            routes = listOf(
                TransitRoute(1, "cgb", "Craigieburn", "Craigieburn Line", TransitMode.Train),
                TransitRoute(2, "upf", "Upfield", "Upfield Line", TransitMode.Train),
            ),
            services = listOf(weekdayService()),
            trips = listOf(
                PatternTrip(1, 1, 1, 1, "City", intArrayOf(1, 2), intArrayOf(10 * 3600, 10 * 3600 + 600)),
                PatternTrip(2, 2, 1, 2, "City", intArrayOf(1, 2), intArrayOf(9 * 3600 + 55 * 60, 10 * 3600 + 300)),
            ),
        )
    }
}
