package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.gtfs.CachedTransitBoard
import com.jhellerstedt.melbourne.gtfs.TransitResultCache
import com.jhellerstedt.melbourne.ui.PickerItem
import com.jhellerstedt.melbourne.ui.bestGuesses
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TransitCacheAndPickerTest {
    @Test
    fun repeatLocationReturnsTheCachedTransitBoard() {
        val cache = TransitResultCache()
        val board = sampleBoard("North Melbourne")
        cache.put(-37.80876, 144.94698, "Inbound", "nme", "57", "241", board)
        val hit = cache.get(-37.80880, 144.94700, "Inbound", "nme", "57", "241")
        assertEquals(board, hit)
    }

    @Test
    fun cacheKeepsOnlyTheLastTenLocations() {
        val cache = TransitResultCache()
        repeat(11) { index ->
            cache.put(
                latitude = -37.8000 - index * 0.01,
                longitude = 144.9600,
                direction = "Inbound",
                trainStationId = null,
                tramRouteId = null,
                busRouteId = null,
                board = sampleBoard("stop-$index"),
            )
        }
        assertNull(cache.get(-37.8000, 144.9600, "Inbound", null, null, null))
        assertEquals("stop-10", cache.get(-37.9000, 144.9600, "Inbound", null, null, null)?.trainName)
        assertEquals(10, cache.size)
    }

    @Test
    fun pickerGuessesPreferPrefixThenSubstringAsTheQueryChanges() {
        val items = listOf(
            PickerItem("nme", "North Melbourne"),
            PickerItem("mel", "Melbourne Central"),
            PickerItem("flg", "Flagstaff"),
            PickerItem("57", "57"),
            PickerItem("257", "257"),
        )
        assertEquals(listOf("North Melbourne"), bestGuesses(items, "nor").map { it.label })
        assertEquals(listOf("57", "257"), bestGuesses(items, "57").map { it.label })
        assertEquals(listOf("Melbourne Central", "North Melbourne"), bestGuesses(items, "mel").map { it.label })
        assertEquals(items.map { it.label }, bestGuesses(items, "").map { it.label })
    }

    private fun sampleBoard(trainName: String) = CachedTransitBoard(
        trainName = trainName,
        trainTimes = listOf("0 min", "1 min"),
        tramRoute = "57 tram",
        tramStop = "Victoria St",
        tramTimes = listOf("4 min", "12 min"),
        busRoute = "241 bus",
        busStop = "Dryburgh St",
        busTimes = listOf("6 min", "18 min"),
    )
}
