package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.weather.ArpansaReading
import com.jhellerstedt.melbourne.weather.BomForecastSnapshot
import com.jhellerstedt.melbourne.weather.BomHourlyPoint
import com.jhellerstedt.melbourne.weather.BomObservation
import com.jhellerstedt.melbourne.weather.BomThreeHourlyPoint
import com.jhellerstedt.melbourne.weather.UnitSystem
import com.jhellerstedt.melbourne.weather.WeatherForecastCache
import com.jhellerstedt.melbourne.weather.WeatherOpenRefresh
import com.jhellerstedt.melbourne.weather.weatherCellsFor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeatherForecastCacheTest {
    private val now = Instant.parse("2026-12-31T07:20:00Z")
    private val later = now.plus(Duration.ofHours(2))

    @Test
    fun cacheKeepsTheNextSixHoursAndRoundTrips() {
        val cache = sampleCache(now)
        assertEquals(7, cache.hourly.size)
        assertEquals(now.minus(Duration.ofMinutes(20)), cache.hourly.first().timeUtc)
        assertEquals(now.minus(Duration.ofMinutes(20)).plus(Duration.ofHours(6)), cache.hourly.last().timeUtc)
        assertEquals(cache, WeatherForecastCache.decode(cache.encode()))
        assertTrue(cache.canShow(later))
        assertFalse(cache.isStale(later))
        assertTrue(cache.isStale(now.plus(Duration.ofHours(7))))
    }

    @Test
    fun cachedForecastReassemblesLaterHoursAndKeepsArpansaFreshness() {
        val cache = sampleCache(now)
        val atOpen = cache.weatherAt(now)
        assertEquals(18.2, atOpen.currentTempC)
        assertEquals(1.5, atOpen.currentUvClearSky)
        assertEquals(19.0, atOpen.nextHourTempC)
        assertEquals(10.0, atOpen.rainChance3hPercent)
        assertEquals(3.0, atOpen.uvClearSky)

        val afterTwoHours = cache.weatherAt(later)
        assertEquals(18.2, afterTwoHours.currentTempC)
        assertEquals(4.0, afterTwoHours.currentUvClearSky)
        assertEquals(21.0, afterTwoHours.nextHourTempC)
        assertEquals(10.0, afterTwoHours.rainChance3hPercent)
        assertEquals(5.0, afterTwoHours.uvClearSky)
    }

    @Test
    fun cachedCellsRespectMetricAndImperialUnits() {
        val weather = sampleCache(now).weatherAt(now)
        val metric = weatherCellsFor(weather, UnitSystem.Metric)
        val imperial = weatherCellsFor(weather, UnitSystem.Imperial)
        assertEquals(listOf("18°", "0mm", "15kph", "UV 2"), metric.first.values())
        assertEquals(listOf("19°", "10%", "15kph", "UV 3"), metric.second.values())
        assertEquals(listOf("65°", "0mm", "9mph", "UV 2"), imperial.first.values())
        assertEquals(listOf("66°", "10%", "9mph", "UV 3"), imperial.second.values())
    }

    @Test
    fun cachedValuesAreShownBeforeRefreshCompletesAndSuccessfulRefreshUpdatesCache() = runBlocking {
        val store = MemoryWeatherStore(sampleCache(now).encode())
        val fetchStarted = CompletableDeferred<Unit>()
        val releaseFetch = CompletableDeferred<BomForecastSnapshot>()
        val refresh = WeatherOpenRefresh(
            loadEncoded = { store.value },
            saveEncoded = { store.value = it },
            fetchSnapshot = { _, _, _ ->
                fetchStarted.complete(Unit)
                releaseFetch.await()
            },
            fetchArpansa = { null },
        )
        val shown = mutableListOf<List<String>>()
        val job = async {
            refresh.openThenRefresh(-37.81, 144.96, now) { weather ->
                val cells = weatherCellsFor(weather, UnitSystem.Metric)
                shown += cells.first.values() + cells.second.values()
            }
        }

        fetchStarted.await()
        yield()
        assertEquals(
            listOf("18°", "0mm", "15kph", "UV 2", "19°", "10%", "15kph", "UV 3"),
            shown.single(),
        )
        assertFalse(job.isCompleted)

        releaseFetch.complete(freshSnapshot(now))
        val fresh = job.await()
        assertNotNull(fresh)
        assertEquals(22.4, fresh.currentTempC)
        assertEquals(2, shown.size)
        assertEquals(
            listOf("22°", "1mm", "22kph", "UV 3", "23°", "40%", "25kph", "UV 4"),
            shown.last(),
        )
        val updated = WeatherForecastCache.decode(store.value)
        assertNotNull(updated)
        assertEquals(22.4, updated.observation?.temperatureC)
        assertEquals(23.0, updated.weatherAt(now).nextHourTempC)
        assertEquals(40.0, updated.weatherAt(now).rainChance3hPercent)
        assertEquals(now, updated.fetchedAt)
    }

    @Test
    fun missingOrStaleCacheDoesNotBlockFetchAndFailedFetchKeepsCache() = runBlocking {
        val missing = MemoryWeatherStore(null)
        var missingFetches = 0
        val missingRefresh = WeatherOpenRefresh(
            loadEncoded = { missing.value },
            saveEncoded = { missing.value = it },
            fetchSnapshot = { _, _, _ ->
                missingFetches += 1
                freshSnapshot(now)
            },
            fetchArpansa = { null },
        )
        assertNull(missingRefresh.cachedWeather(now))
        val missingShown = mutableListOf<Double>()
        missingRefresh.openThenRefresh(-37.81, 144.96, now) { weather ->
            weather.currentTempC?.let(missingShown::add)
        }
        assertEquals(1, missingFetches)
        assertEquals(listOf(22.4), missingShown)
        assertNotNull(WeatherForecastCache.decode(missing.value))

        val staleCache = sampleCache(now.minus(Duration.ofHours(8)))
        assertTrue(staleCache.isStale(now))
        val stale = MemoryWeatherStore(staleCache.encode())
        var staleFetches = 0
        val staleRefresh = WeatherOpenRefresh(
            loadEncoded = { stale.value },
            saveEncoded = { stale.value = it },
            fetchSnapshot = { _, _, _ ->
                staleFetches += 1
                freshSnapshot(now)
            },
            fetchArpansa = { null },
        )
        val staleShown = mutableListOf<Double>()
        staleRefresh.openThenRefresh(-37.81, 144.96, now) { weather ->
            weather.currentTempC?.let(staleShown::add)
        }
        assertEquals(1, staleFetches)
        assertEquals(18.2, staleShown.first())
        assertEquals(22.4, staleShown.last())
        assertEquals(22.4, WeatherForecastCache.decode(stale.value)?.observation?.temperatureC)

        val kept = MemoryWeatherStore(sampleCache(now).encode())
        val failing = WeatherOpenRefresh(
            loadEncoded = { kept.value },
            saveEncoded = { kept.value = it },
            fetchSnapshot = { _, _, _ -> error("offline") },
            fetchArpansa = { null },
        )
        val keptShown = mutableListOf<Double>()
        val result = failing.openThenRefresh(-37.81, 144.96, now) { weather ->
            weather.currentTempC?.let(keptShown::add)
        }
        assertEquals(18.2, result?.currentTempC)
        assertEquals(listOf(18.2), keptShown)
        assertEquals(18.2, WeatherForecastCache.decode(kept.value)?.observation?.temperatureC)
    }

    private fun sampleCache(fetchedAt: Instant): WeatherForecastCache {
        return WeatherForecastCache.fromSnapshot(
            snapshot = sampleSnapshot(fetchedAt),
            arpansa = ArpansaReading(
                index = 1.5,
                observedAt = fetchedAt.minus(Duration.ofMinutes(2)),
                status = "ok",
            ),
            latitude = -37.81,
            longitude = 144.96,
            now = fetchedAt,
        )
    }

    private fun sampleSnapshot(start: Instant): BomForecastSnapshot {
        val currentHour = start.minus(Duration.ofMinutes(20))
        val hourly = (0..7).map { offset ->
            BomHourlyPoint(
                timeUtc = currentHour.plus(Duration.ofHours(offset.toLong())),
                temperatureC = 18.0 + offset,
                windMps = 4.0 + offset * 0.2,
                uvClearSky = 2.0 + offset,
            )
        }
        return BomForecastSnapshot(
            observation = BomObservation(temperatureC = 18.2, windMps = 15.0 / 3.6, rainMm = 0.0),
            hourly = hourly,
            threeHourly = listOf(
                BomThreeHourlyPoint(currentHour, currentHour.plus(Duration.ofHours(3)), 5.0),
                BomThreeHourlyPoint(
                    currentHour.plus(Duration.ofHours(3)),
                    currentHour.plus(Duration.ofHours(6)),
                    10.0,
                ),
                BomThreeHourlyPoint(
                    currentHour.plus(Duration.ofHours(6)),
                    currentHour.plus(Duration.ofHours(9)),
                    20.0,
                ),
            ),
        )
    }

    private fun freshSnapshot(start: Instant): BomForecastSnapshot {
        val currentHour = start.minus(Duration.ofMinutes(20))
        return BomForecastSnapshot(
            observation = BomObservation(temperatureC = 22.4, windMps = 22.0 / 3.6, rainMm = 1.0),
            hourly = listOf(
                BomHourlyPoint(currentHour, 22.0, 6.0, 3.0),
                BomHourlyPoint(currentHour.plus(Duration.ofHours(1)), 23.0, 25.0 / 3.6, 4.0),
                BomHourlyPoint(currentHour.plus(Duration.ofHours(2)), 24.0, 7.0, 5.0),
            ),
            threeHourly = listOf(
                BomThreeHourlyPoint(currentHour, currentHour.plus(Duration.ofHours(3)), 15.0),
                BomThreeHourlyPoint(
                    currentHour.plus(Duration.ofHours(3)),
                    currentHour.plus(Duration.ofHours(6)),
                    40.0,
                ),
            ),
        )
    }

    private class MemoryWeatherStore(var value: String?)
}
