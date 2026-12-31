package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.weather.MelbourneWeather
import com.jhellerstedt.melbourne.weather.currentArpansaUv
import com.jhellerstedt.melbourne.weather.parseArpansaMelbourne
import com.jhellerstedt.melbourne.weather.withArpansaUv
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ArpansaUvTest {
    private val now = Instant.parse("2026-12-31T07:22:00Z")
    private val bom = MelbourneWeather(
        currentTempC = 18.2,
        currentWindMps = 8.18,
        currentRainMm = 0.0,
        currentUvClearSky = 1.993197,
        nextHourTempC = 17.5,
        nextHourWindMps = 8.18,
        rainChance3hPercent = 10.0,
        uvClearSky = 0.660073,
    )

    @Test
    fun currentOkMelbourneReadingReplacesOnlyTheFirstRowUv() {
        val reading = parseArpansaMelbourne(feed(status = "ok", utc = "2026/12/31 07:20", index = "1.5"))
        assertEquals(1.5, currentArpansaUv(reading, now))
        val weather = bom.withArpansaUv(reading, now)
        assertEquals(1.5, weather.currentUvClearSky)
        assertEquals(0.660073, weather.uvClearSky)
    }

    @Test
    fun missingStaleOrUnavailableReadingsKeepBomOnBothRows() {
        assertEquals(bom, bom.withArpansaUv(null, now))
        val stale = parseArpansaMelbourne(feed(status = "ok", utc = "2026/12/31 06:50", index = "1.5"))
        assertNull(currentArpansaUv(stale, now))
        assertEquals(bom, bom.withArpansaUv(stale, now))
        val unavailable = parseArpansaMelbourne(feed(status = "NA", utc = "2026/12/31 07:20", index = "1.5"))
        assertNull(currentArpansaUv(unavailable, now))
        assertEquals(bom, bom.withArpansaUv(unavailable, now))
        assertNull(parseArpansaMelbourne("<stations></stations>"))
    }

    private fun feed(
        status: String,
        utc: String,
        index: String,
    ): String {
        return """
            <stations>
              <location id="Sydney">
                <name>syd</name>
                <index>0.2</index>
                <status>ok</status>
                <utcdatetime>2026/12/31 07:21</utcdatetime>
              </location>
              <location id="Melbourne">
                <name>mel</name>
                <index>$index</index>
                <time>5:20 PM</time>
                <date>31/12/2026</date>
                <utcdatetime>$utc</utcdatetime>
                <status>$status</status>
              </location>
            </stations>
        """.trimIndent()
    }
}
