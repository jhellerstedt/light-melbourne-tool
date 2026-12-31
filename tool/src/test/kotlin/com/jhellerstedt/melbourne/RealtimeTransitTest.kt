package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.CachedTransitBoard
import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.ModeBoard
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitResultCache
import com.jhellerstedt.melbourne.gtfs.TransitStop
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.transit.MemoryQuotaStore
import com.jhellerstedt.melbourne.transit.RealtimeBoardMerger
import com.jhellerstedt.melbourne.transit.RealtimeRefresh
import com.jhellerstedt.melbourne.transit.RecordingTransitHttp
import com.jhellerstedt.melbourne.transit.StopIdMap
import com.jhellerstedt.melbourne.transit.TransitApiClient
import com.jhellerstedt.melbourne.transit.TransitQuota
import com.jhellerstedt.melbourne.transit.TransitSecrets
import com.jhellerstedt.melbourne.transit.TransitStopMapper
import com.jhellerstedt.melbourne.transit.parseNearbyStops
import com.jhellerstedt.melbourne.transit.parseStopDepartures
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RealtimeTransitTest {
    private val now = Instant.ofEpochSecond(1_766_282_200)
    private val melbourneNow = ZonedDateTime.ofInstant(now, ZoneId.of("Australia/Melbourne"))

    @Test
    fun quotaAllowsFiveCallsInAMinuteAndBlocksTheSixth() {
        val quota = TransitQuota(MemoryQuotaStore())
        repeat(5) { assertTrue(quota.tryAcquire(now.plusSeconds(it.toLong()))) }
        assertFalse(quota.tryAcquire(now.plusSeconds(10)))
        assertTrue(quota.tryAcquire(now.plusSeconds(61)))
    }

    @Test
    fun quotaBlocksTheCallAfterFifteenHundredInAMelbourneMonth() {
        val store = MemoryQuotaStore()
        val quota = TransitQuota(store)
        store.monthKey = TransitQuota.monthKey(now)
        store.monthCount = 1_500
        assertFalse(quota.tryAcquire(now))
        val january = ZonedDateTime.of(2026, 1, 1, 0, 1, 0, 0, ZoneId.of("Australia/Melbourne")).toInstant()
        assertTrue(quota.tryAcquire(january))
    }

    @Test
    fun mapperPrefersRawStopIdThenCoordinatesAndRouteType() {
        val stops = parseNearbyStops(fixture("nearby_stops.json"))
        val train = TransitStop(1, "vic:rail:NME", "North Melbourne", -37.9412, 144.9021, TransitMode.Train, true)
        val tram = TransitStop(2, "missing-tram", "Stop 1", -37.80876, 144.94698, TransitMode.Tram, true)
        assertEquals("vic:rail:NME", TransitStopMapper.map(train, stops))
        assertEquals("1:57001", TransitStopMapper.map(tram, stops))
        val bus = TransitStop(3, "bus-241", "Dryburgh St", -37.80910, 144.94740, TransitMode.Bus, true)
        assertEquals("1:24101", TransitStopMapper.map(bus, stops))
        val far = tram.copy(latitude = -38.5, longitude = 145.5)
        assertNull(TransitStopMapper.map(far, stops))
    }

    @Test
    fun clientUsesOnlyDocumentedGetPathsAndKeepsTheKeyOutOfTheQuery() {
        val http = RecordingTransitHttp(
            nearbyBody = fixture("nearby_stops.json"),
            departuresBody = fixture("stop_departures.json"),
        )
        val client = TransitApiClient(
            apiKey = "fixture-key",
            http = http,
            quota = TransitQuota(MemoryQuotaStore()),
        )
        runBlocking {
            client.nearbyStops(-37.80876, 144.94698, maxDistanceMeters = 400)
            client.stopDepartures(listOf("vic:rail:NME", "1:57001"))
        }
        assertEquals(listOf("/v4/public/nearby_stops", "/v4/public/stop_departures"), http.paths)
        http.queries.forEach { query ->
            assertFalse(query.containsKey("apiKey"))
            assertFalse(query.values.any { it.contains("fixture-key") })
        }
        assertEquals("true", http.queries[1]["should_update_realtime"])
        assertEquals("10", http.queries[1]["max_num_departures"])
        assertEquals("false", http.queries[1]["include_stops_and_shapes"])
        assertTrue(http.headers.all { it["apiKey"] == "fixture-key" })
        assertTrue(http.urls.all { it.startsWith("https://external.transitapp.com/") })
    }

    @Test
    fun clientSkipsTheNetworkWhenQuotaIsExhaustedOrTheKeyIsMissing() {
        val http = RecordingTransitHttp(fixture("nearby_stops.json"), fixture("stop_departures.json"))
        val empty = TransitApiClient("", http, TransitQuota(MemoryQuotaStore()))
        assertNull(runBlocking { empty.nearbyStops(-37.8, 144.9, 150) })
        val store = MemoryQuotaStore().apply {
            monthKey = TransitQuota.monthKey(Instant.now())
            monthCount = 1_500
        }
        val exhausted = TransitApiClient("fixture-key", http, TransitQuota(store))
        assertNull(runBlocking { exhausted.stopDepartures(listOf("1:57001")) })
        assertTrue(http.paths.isEmpty())
    }

    @Test
    fun mergerUsesLiveTimesAndDropsCancelledTrips() {
        val parsed = parseStopDepartures(fixture("stop_departures.json"))
        val scheduled = ModeBoard(
            mode = TransitMode.Tram,
            stop = TransitStop(2, "missing-tram", "Stop 1", -37.80876, 144.94698, TransitMode.Tram, true),
            routeLabel = "57 tram",
            times = listOf("9 min", "19 min"),
            lineLabel = "Flinders Street Station",
        )
        val merged = RealtimeBoardMerger.overlay(
            scheduled = scheduled,
            departures = parsed,
            globalStopId = "1:57001",
            homeRouteShortName = "57",
            direction = TravelDirection.Inbound,
            destinationName = "Flinders Street Station",
            now = now,
        )
        assertTrue(merged.live)
        assertEquals(listOf("2 min", "11 min"), merged.board.times)
    }

    @Test
    fun mergerFallsBackWhenTransitHasNoUsableRealtime() {
        val parsed = parseStopDepartures(fixture("stop_departures.json"))
        val scheduled = ModeBoard(
            mode = TransitMode.Bus,
            stop = TransitStop(3, "bus-241", "Dryburgh St", -37.80910, 144.94740, TransitMode.Bus, true),
            routeLabel = "241 bus",
            times = listOf("6 min", "18 min"),
            lineLabel = "North Melbourne Station",
        )
        val merged = RealtimeBoardMerger.overlay(
            scheduled = scheduled,
            departures = parsed,
            globalStopId = "1:24101",
            homeRouteShortName = "241",
            direction = TravelDirection.Inbound,
            destinationName = "North Melbourne Station",
            now = now,
        )
        assertFalse(merged.live)
        assertEquals(listOf("6 min", "18 min"), merged.board.times)
    }

    @Test
    fun mergerFillsAMissingSecondLiveTimeFromTheBundledBoard() {
        val parsed = parseStopDepartures(fixture("stop_departures.json"))
        val scheduled = ModeBoard(
            mode = TransitMode.Train,
            stop = TransitStop(1, "vic:rail:NME", "North Melbourne", -37.9412, 144.9021, TransitMode.Train, true),
            routeLabel = null,
            times = listOf("4 min", "14 min"),
            lineLabel = "Upfield Line",
        )
        val outbound = RealtimeBoardMerger.overlay(
            scheduled = scheduled,
            departures = parsed,
            globalStopId = "vic:rail:NME",
            homeRouteShortName = null,
            direction = TravelDirection.Outbound,
            destinationName = "Upfield",
            now = now,
        )
        assertTrue(outbound.live)
        assertEquals(listOf("8 min", "14 min"), outbound.board.times)
        val inbound = RealtimeBoardMerger.overlay(
            scheduled = scheduled,
            departures = parsed,
            globalStopId = "vic:rail:NME",
            homeRouteShortName = null,
            direction = TravelDirection.Inbound,
            destinationName = "Flinders Street",
            now = now,
        )
        assertTrue(inbound.live)
        assertEquals(listOf("4 min", "13 min"), inbound.board.times)
    }

    @Test
    fun staleRealtimeOlderThanFiveMinutesIsNotPreferred() {
        val stale = fixture("stop_departures.json").replace("\"rt_updated_at\": 1766282280", "\"rt_updated_at\": 1766281800")
        val parsed = parseStopDepartures(stale)
        val scheduled = ModeBoard(
            mode = TransitMode.Tram,
            stop = TransitStop(2, "missing-tram", "Stop 1", -37.80876, 144.94698, TransitMode.Tram, true),
            routeLabel = "57 tram",
            times = listOf("9 min", "19 min"),
            lineLabel = "Flinders Street Station",
        )
        val merged = RealtimeBoardMerger.overlay(
            scheduled = scheduled,
            departures = parsed,
            globalStopId = "1:57001",
            homeRouteShortName = "57",
            direction = TravelDirection.Inbound,
            destinationName = "Flinders Street Station",
            now = now,
        )
        assertFalse(merged.live)
        assertEquals(listOf("9 min", "19 min"), merged.board.times)
    }

    @Test
    fun refreshSpendsZeroCallsWhenTheRealtimeBoardIsFresh() {
        val cache = TransitResultCache()
        val board = sampleBoard()
        cache.put(-37.80876, 144.94698, "Inbound", "nme", "57", "241", board, realtimeFetchedAtMillis = now.toEpochMilli())
        cache.put(-37.80876, 144.94698, "Outbound", "nme", "57", "241", board, realtimeFetchedAtMillis = now.toEpochMilli())
        val plan = RealtimeRefresh.plan(
            cache = cache,
            latitude = -37.80880,
            longitude = 144.94700,
            home = HomePreferences("nme", "57", "241"),
            chosenStopIds = listOf("vic:rail:NME", "missing-tram", "bus-241"),
            stopIds = StopIdMap(mapOf("vic:rail:NME" to "vic:rail:NME", "missing-tram" to "1:57001", "bus-241" to "1:24101")),
            nowMillis = now.toEpochMilli(),
            hasKey = true,
        )
        assertEquals(0, plan.transitCalls)
        assertTrue(plan.useCachedRealtime)
    }

    @Test
    fun refreshSpendsOneCallWhenStopsAreAlreadyMappedAndTwoWhenMappingIsNeeded() {
        val cache = TransitResultCache()
        val mapped = RealtimeRefresh.plan(
            cache = cache,
            latitude = -37.80876,
            longitude = 144.94698,
            home = HomePreferences("nme", "57", "241"),
            chosenStopIds = listOf("vic:rail:NME", "missing-tram", "bus-241"),
            stopIds = StopIdMap(mapOf("vic:rail:NME" to "vic:rail:NME", "missing-tram" to "1:57001", "bus-241" to "1:24101")),
            nowMillis = now.toEpochMilli(),
            hasKey = true,
        )
        assertEquals(1, mapped.transitCalls)
        val unmapped = mapped.copy()
        val needsMap = RealtimeRefresh.plan(
            cache = cache,
            latitude = -37.80876,
            longitude = 144.94698,
            home = HomePreferences("nme", "57", "241"),
            chosenStopIds = listOf("vic:rail:NME", "missing-tram", "bus-241"),
            stopIds = StopIdMap(emptyMap()),
            nowMillis = now.toEpochMilli(),
            hasKey = true,
        )
        assertEquals(2, needsMap.transitCalls)
        val noKey = RealtimeRefresh.plan(
            cache = cache,
            latitude = -37.80876,
            longitude = 144.94698,
            home = HomePreferences(),
            chosenStopIds = listOf("vic:rail:NME"),
            stopIds = StopIdMap(emptyMap()),
            nowMillis = now.toEpochMilli(),
            hasKey = false,
        )
        assertEquals(0, noKey.transitCalls)
        assertEquals(unmapped.transitCalls, 1)
    }

    @Test
    fun toggleReadsTheOtherCachedDirectionWithoutATransitCall() {
        val cache = TransitResultCache()
        cache.put(-37.80876, 144.94698, "Inbound", "nme", "57", "241", sampleBoard("in"), realtimeFetchedAtMillis = now.toEpochMilli())
        cache.put(-37.80876, 144.94698, "Outbound", "nme", "57", "241", sampleBoard("out"), realtimeFetchedAtMillis = now.toEpochMilli())
        assertEquals("out", cache.get(-37.80876, 144.94698, "Outbound", "nme", "57", "241")?.trainName)
        assertEquals(0, RealtimeRefresh.toggleCalls())
    }

    @Test
    fun cacheRoundTripKeepsRealtimeFreshnessAndNeverStoresAKey() {
        val cache = TransitResultCache()
        cache.put(
            -37.80876,
            144.94698,
            "Inbound",
            "nme",
            "57",
            "241",
            sampleBoard(),
            realtimeFetchedAtMillis = now.toEpochMilli(),
        )
        val encoded = cache.encode()
        assertFalse(encoded.contains("apiKey", ignoreCase = true))
        assertFalse(encoded.contains("fixture-key"))
        val restored = TransitResultCache()
        restored.decode(encoded)
        assertEquals(now.toEpochMilli(), restored.realtimeFetchedAt(-37.80876, 144.94698, "nme", "57", "241"))
        val board = restored.get(-37.80876, 144.94698, "Inbound", "nme", "57", "241")
        assertEquals("Victoria St/Errol St #11", board?.tramPlace)
        assertEquals("North Melbourne Station/Dryburgh St", board?.busPlace)
        assertEquals("Flinders Street", board?.trainDestination)
        assertEquals("Flinders Street Station", board?.tramStop)
        assertEquals("North Melbourne Station", board?.busStop)
    }

    @Test
    fun secretsAreRedactedAndTheLoaderReadsOnlyUntrackedFiles() {
        val redacted = TransitSecrets.redact("apiKey: fixture-key failed", "fixture-key")
        assertFalse(redacted.contains("fixture-key"))
        assertTrue(redacted.contains("apiKey"))
        val loaded = TransitSecrets.load(
            localProperties = "sdk.dir=/tmp\ntransitApiKey=from-local\n",
            transitProperties = "transitApiKey=from-file\n",
        )
        assertEquals("from-file", loaded)
        assertEquals("", TransitSecrets.load(localProperties = "sdk.dir=/tmp\n", transitProperties = null))
        assertEquals(melbourneNow.monthValue, 12)
        assertEquals("2025-12", TransitQuota.monthKey(now))
        assertEquals(LatLon(-37.8, 144.9).latitude, -37.8)
    }

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("transit/$name")).readText()

    private fun sampleBoard(trainName: String = "North Melbourne") = CachedTransitBoard(
        trainName = trainName,
        trainLine = "Craigieburn Line",
        trainDestination = "Flinders Street",
        trainTimes = listOf("0 min", "1 min"),
        tramRoute = "57 tram",
        tramStop = "Flinders Street Station",
        tramPlace = "Victoria St/Errol St #11",
        tramTimes = listOf("4 min", "12 min"),
        busRoute = "241 bus",
        busStop = "North Melbourne Station",
        busPlace = "North Melbourne Station/Dryburgh St",
        busTimes = listOf("6 min", "18 min"),
    )
}
