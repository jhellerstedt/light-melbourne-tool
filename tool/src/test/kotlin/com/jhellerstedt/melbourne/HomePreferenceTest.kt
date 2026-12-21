package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitRoute
import com.jhellerstedt.melbourne.gtfs.TransitStop
import com.jhellerstedt.melbourne.gtfs.chooseStop
import kotlin.test.Test
import kotlin.test.assertEquals

class HomePreferenceTest {
    private val here = LatLon(-37.8000, 144.9600)
    private val flinders = LatLon(-37.8183, 144.9670)

    @Test
    fun prefersHomeTramStopWithin400mOfNearest() {
        val nearest = TransitStop(1, "near", "Near stop", -37.8001, 144.9600, TransitMode.Tram, true)
        val home = TransitStop(2, "home", "Home route stop", -37.8025, 144.9600, TransitMode.Tram, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 99,
            stops = listOf(nearest, home),
            routes = listOf(TransitRoute(7, "route-57", "57", "West Maribyrnong", TransitMode.Tram)),
            services = listOf(weekdayService()),
            trips = listOf(
                trip(1, 7, intArrayOf(2, 99)),
            ),
        )
        val chosen = chooseStop(
            store,
            TransitMode.Tram,
            here,
            HomePreferences(tramRouteId = "route-57"),
        )
        assertEquals("home", chosen?.stop?.stopId)
    }

    @Test
    fun ignoresHomeStopMoreThan400mFartherThanNearest() {
        val nearest = TransitStop(1, "near", "Near stop", -37.8001, 144.9600, TransitMode.Tram, true)
        val farHome = TransitStop(2, "home", "Far home stop", -37.8100, 144.9600, TransitMode.Tram, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 99,
            stops = listOf(nearest, farHome),
            routes = listOf(TransitRoute(7, "route-57", "57", "West Maribyrnong", TransitMode.Tram)),
            services = listOf(weekdayService()),
            trips = listOf(trip(1, 7, intArrayOf(2, 99))),
        )
        val chosen = chooseStop(
            store,
            TransitMode.Tram,
            here,
            HomePreferences(tramRouteId = "route-57"),
        )
        assertEquals("near", chosen?.stop?.stopId)
    }

    @Test
    fun emptyHomeSettingUsesTrueNearest() {
        val nearest = TransitStop(1, "near", "Near stop", -37.8001, 144.9600, TransitMode.Bus, true)
        val other = TransitStop(2, "other", "Other stop", -37.8010, 144.9600, TransitMode.Bus, true)
        val store = MemoryTransitStore(
            flinders = flinders,
            flindersStopIdx = 99,
            stops = listOf(nearest, other),
            routes = emptyList(),
            services = emptyList(),
            trips = emptyList(),
        )
        val chosen = chooseStop(store, TransitMode.Bus, here, HomePreferences())
        assertEquals("near", chosen?.stop?.stopId)
    }

    private fun trip(idx: Int, routeIdx: Int, stops: IntArray) =
        com.jhellerstedt.melbourne.gtfs.PatternTrip(
            tripIdx = idx,
            routeIdx = routeIdx,
            serviceIdx = 1,
            patternIdx = idx,
            headsign = "",
            stopIdxs = stops,
            departures = IntArray(stops.size) { 8 * 3600 },
        )
}
