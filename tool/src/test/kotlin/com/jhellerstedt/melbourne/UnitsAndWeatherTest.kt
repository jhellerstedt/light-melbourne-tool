package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.weather.UnitSystem
import com.jhellerstedt.melbourne.weather.assembleWeather
import com.jhellerstedt.melbourne.weather.formatTemperature
import com.jhellerstedt.melbourne.weather.formatWindKmh
import com.jhellerstedt.melbourne.weather.weatherCells
import com.jhellerstedt.melbourne.weather.weatherClockLabels
import com.jhellerstedt.melbourne.weather.parseHourly
import com.jhellerstedt.melbourne.weather.parseObservation
import com.jhellerstedt.melbourne.weather.parsePlaceSearch
import com.jhellerstedt.melbourne.weather.parseThreeHourly
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnitsAndWeatherTest {
    @Test
    fun convertsMetricAndImperial() {
        assertEquals("35°", formatTemperature(35.2, UnitSystem.Metric))
        assertEquals("95°", formatTemperature(35.0, UnitSystem.Imperial))
        assertEquals("20kph", formatWindKmh(20.0 / 3.6, UnitSystem.Metric))
        assertEquals("12mph", formatWindKmh(20.0 / 3.6, UnitSystem.Imperial))
        assertEquals(
            listOf("36°", "0mm", "15kph", "UV 13"),
            weatherCells("36°", "0mm", "15kph", "13").values(),
        )
        assertEquals(
            listOf("36°", "6%", "11kph", "UV 11"),
            weatherCells("36°", "6%", "11kph", "11").values(),
        )
    }

    @Test
    fun weatherRowsUseMelbourneClockTimesThreeHoursApart() {
        val melbourne = ZoneId.of("Australia/Melbourne")
        assertEquals(
            "15:27" to "18:27",
            weatherClockLabels(ZonedDateTime.of(2026, 12, 23, 15, 27, 0, 0, melbourne)),
        )
        assertEquals(
            "23:10" to "02:10",
            weatherClockLabels(ZonedDateTime.of(2026, 12, 23, 23, 10, 0, 0, melbourne)),
        )
    }

    @Test
    fun parsesBomPayloadsAndAssemblesHomeFields() {
        val place = parsePlaceSearch(
            """
            {"coordinate_information":{"gridcells":{"forecast":{"x":553,"y":144}}},
             "place":{"id":"bvic_pt042","gridcells":{"forecast":{"x":553,"y":144}}}}
            """.trimIndent(),
        )
        assertEquals(553, place.gridX)
        assertEquals(144, place.gridY)

        val observation = parseObservation(
            """
            {"obs":{"temp":{"dry_bulb_1min_cel":34.7},"wind":{"speed_10m_mps":4.167}}}
            """.trimIndent(),
        )
        assertEquals(34.7, observation.temperatureC)

        val hourly = parseHourly(
            """
            {"fcst":[{"1hourly":[{"time_utc":"2026-12-21T03:00:00Z","atm":{"surf_air":{
              "temp_cel":35.4,
              "wind":{"speed_10m_avg_mps":3.241},
              "radiation":{"uv_clear_sky_code":12.64}
            }}}]}]}
            """.trimIndent(),
        )
        val rain = parseThreeHourly(
            """
            {"fcst":[{"3hourly":[{"start_time_utc":"2026-12-21T03:00:00Z","end_time_utc":"2026-12-21T06:00:00Z",
              "atm":{"surf_air":{"precip":{"precip_any_probability_percent":7.0}}}}]}]}
            """.trimIndent(),
        )
        val weather = assembleWeather(
            observation,
            hourly,
            rain,
            Instant.parse("2026-12-21T02:50:00Z"),
        )
        assertEquals(34.7, weather.currentTempC)
        assertEquals(35.4, weather.nextHourTempC)
        assertEquals(7.0, weather.rainChance3hPercent)
        assertEquals(12.64, weather.uvClearSky)
        assertTrue(weather.nextHourWindMps != null)
    }
}
