package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.TripDirection
import com.jhellerstedt.melbourne.gtfs.classifyTripDirection
import com.jhellerstedt.melbourne.gtfs.matches
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DirectionTest {
    private val flinders = LatLon(-37.8183, 144.9670)
    private val north = LatLon(-37.7730, 144.9410) // north of CBD
    private val south = LatLon(-37.8500, 144.9900) // south of CBD
    private val fartherNorth = LatLon(-37.7400, 144.9200)

    @Test
    fun northStopTowardFlindersIsInbound() {
        val direction = classifyTripDirection(
            stopCoordinates = listOf(north, flinders, south),
            boardingIndex = 0,
            flinders = flinders,
        )
        assertEquals(TripDirection.Inbound, direction)
        assertTrue(direction.matches(TravelDirection.Inbound))
    }

    @Test
    fun southStopTowardFlindersIsInbound() {
        val direction = classifyTripDirection(
            stopCoordinates = listOf(south, flinders, north),
            boardingIndex = 0,
            flinders = flinders,
        )
        assertEquals(TripDirection.Inbound, direction)
    }

    @Test
    fun flindersDeparturesAreOutbound() {
        val direction = classifyTripDirection(
            stopCoordinates = listOf(flinders, north),
            boardingIndex = 0,
            flinders = flinders,
        )
        assertEquals(TripDirection.Outbound, direction)
        assertTrue(direction.matches(TravelDirection.Outbound))
    }

    @Test
    fun leavingFlindersFromNorthStopIsOutbound() {
        val direction = classifyTripDirection(
            stopCoordinates = listOf(north, fartherNorth),
            boardingIndex = 0,
            flinders = flinders,
        )
        assertEquals(TripDirection.Outbound, direction)
    }

    @Test
    fun unclassifiedTripIsHiddenFromBothDirections() {
        val same = LatLon(-37.9000, 145.2000)
        val nearby = LatLon(-37.9001, 145.2001)
        val direction = classifyTripDirection(
            stopCoordinates = listOf(same, nearby),
            boardingIndex = 0,
            flinders = flinders,
        )
        assertEquals(TripDirection.Unclassified, direction)
        assertFalse(direction.matches(TravelDirection.Inbound))
        assertFalse(direction.matches(TravelDirection.Outbound))
    }
}
