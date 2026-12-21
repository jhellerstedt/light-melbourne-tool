package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.weather.assembleWeather
import com.jhellerstedt.melbourne.weather.nearestObservationStation
import com.jhellerstedt.melbourne.weather.parseObservation
import com.jhellerstedt.melbourne.weather.parseObservationStations
import com.jhellerstedt.melbourne.weather.parsePlaceSearch
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StationLookupTest {
    @Test
    fun placeSearchWithoutBomStationLeavesStationIdEmpty() {
        val place = parsePlaceSearch(
            """
            {"coordinate_information":{"gridcells":{"forecast":{"x":553,"y":144}}},
             "place":{"id":"o2207978609","type":"place","feature_code":"place",
               "gridcells":{"forecast":{"x":553,"y":144}},
               "location_hierarchy":{"nearby":[
                 {"type":"place","feature_code":"place","id":"o1","name":"West Melbourne","distance":400}
               ]}}}
            """.trimIndent(),
        )
        assertNull(place.stationId)
    }

    @Test
    fun placeSearchUsesBomStationWhenGpsIsOnTheStation() {
        val place = parsePlaceSearch(
            """
            {"coordinate_information":{"gridcells":{"forecast":{"x":553,"y":143}}},
             "place":{"id":"86338","type":"bom_stn","feature_code":"bom_stn",
               "gridcells":{"forecast":{"x":553,"y":143}}}}
            """.trimIndent(),
        )
        assertEquals("86338", place.stationId)
    }

    @Test
    fun nearestBundledStationFindsOlympicParkFromNorthMelbourne() {
        val stations = parseObservationStations(
            """
            [
              {"id":"86338","name":"Melbourne (Olympic Park)","lat":-37.8255,"lon":144.9816},
              {"id":"86038","name":"Essendon Airport","lat":-37.7276,"lon":144.9066}
            ]
            """.trimIndent(),
        )
        val nearest = nearestObservationStation(-37.808762, 144.946985, stations)
        assertEquals("86338", nearest?.id)
    }

    @Test
    fun observationParserReadsCurrentRainAndAssembleKeepsNowAndForecast() {
        val observation = parseObservation(
            """
            {"obs":{"temp":{"dry_bulb_1min_cel":35.7},"wind":{"speed_10m_mps":2.881},
              "precip":{"1h_total_mm":0.0}}}
            """.trimIndent(),
        )
        assertEquals(0.0, observation.rainMm)

        val weather = assembleWeather(
            observation = observation,
            hourly = listOf(
                com.jhellerstedt.melbourne.weather.BomHourlyPoint(
                    timeUtc = Instant.parse("2026-12-21T03:00:00Z"),
                    temperatureC = 35.4,
                    windMps = 3.0,
                    uvClearSky = 11.0,
                ),
                com.jhellerstedt.melbourne.weather.BomHourlyPoint(
                    timeUtc = Instant.parse("2026-12-21T04:00:00Z"),
                    temperatureC = 36.0,
                    windMps = 3.2,
                    uvClearSky = 12.0,
                ),
            ),
            threeHourly = listOf(
                com.jhellerstedt.melbourne.weather.BomThreeHourlyPoint(
                    startUtc = Instant.parse("2026-12-21T03:00:00Z"),
                    endUtc = Instant.parse("2026-12-21T06:00:00Z"),
                    rainChancePercent = 7.0,
                ),
                com.jhellerstedt.melbourne.weather.BomThreeHourlyPoint(
                    startUtc = Instant.parse("2026-12-21T06:00:00Z"),
                    endUtc = Instant.parse("2026-12-21T09:00:00Z"),
                    rainChancePercent = 12.0,
                ),
            ),
            now = Instant.parse("2026-12-21T03:30:00Z"),
        )
        assertEquals(35.7, weather.currentTempC)
        assertEquals(2.881, weather.currentWindMps)
        assertEquals(0.0, weather.currentRainMm)
        assertEquals(11.0, weather.currentUvClearSky)
        assertEquals(36.0, weather.nextHourTempC)
        assertEquals(12.0, weather.rainChance3hPercent)
        assertEquals(3.2, weather.nextHourWindMps)
        assertEquals(12.0, weather.uvClearSky)
    }
}
