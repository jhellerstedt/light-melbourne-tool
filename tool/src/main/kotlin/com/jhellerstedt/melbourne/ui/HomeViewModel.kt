package com.jhellerstedt.melbourne.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import com.jhellerstedt.melbourne.BuildConfig
import com.jhellerstedt.melbourne.geo.Geo
import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.CachedTransitBoard
import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.ModeBoard
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitResultCache
import com.jhellerstedt.melbourne.gtfs.TransitStore
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.boardPlaceName
import com.jhellerstedt.melbourne.gtfs.displayStopName
import com.jhellerstedt.melbourne.gtfs.planModeBoard
import com.jhellerstedt.melbourne.gtfs.trainDestinationName
import com.jhellerstedt.melbourne.transit.KtorTransitHttp
import com.jhellerstedt.melbourne.transit.RealtimeBoardMerger
import com.jhellerstedt.melbourne.transit.RealtimeRefresh
import com.jhellerstedt.melbourne.transit.StopIdMap
import com.jhellerstedt.melbourne.transit.TransitApiClient
import com.jhellerstedt.melbourne.transit.TransitQuota
import com.jhellerstedt.melbourne.transit.TransitRouteDeparture
import com.jhellerstedt.melbourne.transit.TransitStopMapper
import com.jhellerstedt.melbourne.transit.decodeQuota
import com.jhellerstedt.melbourne.transit.encodeQuota
import com.jhellerstedt.melbourne.location.GpsFix
import com.jhellerstedt.melbourne.location.LocationFixes
import com.jhellerstedt.melbourne.location.awaitFreshGpsFix
import com.jhellerstedt.melbourne.location.hasFineLocationPermission
import com.jhellerstedt.melbourne.location.releaseLocationUpdates
import com.jhellerstedt.melbourne.location.requestLocationUpdates
import com.jhellerstedt.melbourne.settings.MelbournePreferences
import com.jhellerstedt.melbourne.weather.ArpansaUvClient
import com.jhellerstedt.melbourne.weather.BomWeatherClient
import com.jhellerstedt.melbourne.weather.MelbourneWeather
import com.jhellerstedt.melbourne.weather.UnitSystem
import com.jhellerstedt.melbourne.weather.WeatherCells
import com.jhellerstedt.melbourne.weather.WeatherOpenRefresh
import com.jhellerstedt.melbourne.weather.parseObservationStations
import com.jhellerstedt.melbourne.weather.unitSystemFromStorage
import com.jhellerstedt.melbourne.weather.weatherCells
import com.jhellerstedt.melbourne.weather.weatherCellsFor
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SimpleLightScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

private val MELBOURNE = ZoneId.of("Australia/Melbourne")

data class HomeUiState(
    val updating: Boolean = true,
    val locationUnavailable: Boolean = false,
    val permissionNeeded: Boolean = false,
    val units: UnitSystem = UnitSystem.Metric,
    val direction: TravelDirection = TravelDirection.Inbound,
    val nowWeather: WeatherCells = weatherCells(null, null, null, null),
    val forecastWeather: WeatherCells = weatherCells(null, null, null, null),
    val trainName: String = "—",
    val trainLine: String = "",
    val trainDestination: String = "",
    val trainTimes: List<String> = listOf("-", "-"),
    val tramRoute: String = "tram",
    val tramStop: String = "",
    val tramPlace: String = "",
    val tramTimes: List<String> = listOf("-", "-"),
    val busRoute: String = "bus",
    val busStop: String = "",
    val busPlace: String = "",
    val busTimes: List<String> = listOf("-", "-"),
    val status: String? = null,
)

class HomeViewModel(
    private val dataStore: DataStore<Preferences>,
    private val openStore: suspend () -> TransitStore,
    stationsJson: String = "[]",
    private val weatherClient: BomWeatherClient = BomWeatherClient(parseObservationStations(stationsJson)),
    private val arpansaClient: ArpansaUvClient = ArpansaUvClient(),
    private val awaitFix: suspend () -> GpsFix? = { awaitFreshGpsFix() },
    private val permissionGranted: suspend () -> Boolean = { hasFineLocationPermission() },
) : LightViewModel<Unit>() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var store: TransitStore? = null
    private var leaseJob: Job? = null
    private var refreshJob: Job? = null
    private val transitCache = TransitResultCache()
    private var cacheLoaded = false
    private var weatherCacheLoaded = false
    private val weatherRefresh = WeatherOpenRefresh(
        loadEncoded = {
            dataStore.data.first()[MelbournePreferences.WEATHER_CACHE]
        },
        saveEncoded = { encoded ->
            dataStore.edit { it[MelbournePreferences.WEATHER_CACHE] = encoded }
        },
        fetchSnapshot = { latitude, longitude, _ ->
            runCatching { weatherClient.fetchSnapshot(latitude, longitude) }.getOrNull()
        },
        fetchArpansa = {
            runCatching { arpansaClient.fetchMelbourne() }.getOrNull()
        },
    )
    private val transitHttp = KtorTransitHttp()
    private val quotaStore = decodeQuota(null)
    private val transitQuota = TransitQuota(quotaStore)
    private var stopIdMap = StopIdMap(emptyMap())
    private val transitClient = TransitApiClient(
        apiKey = BuildConfig.TRANSIT_API_KEY,
        http = transitHttp,
        quota = transitQuota,
    )

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        startLease()
        refresh(force = true)
    }

    override fun onScreenHide(screen: SimpleLightScreen<Unit>) {
        super.onScreenHide(screen)
        leaseJob?.cancel()
        leaseJob = null
        viewModelScope.launch {
            withContext(NonCancellable) { releaseLocationUpdates() }
        }
    }

    fun toggleDirection() {
        val next = if (_uiState.value.direction == TravelDirection.Inbound) {
            TravelDirection.Outbound
        } else {
            TravelDirection.Inbound
        }
        _uiState.update { it.copy(direction = next) }
        val cached = lastFix?.let { fix ->
            transitCache.get(
                latitude = fix.latitude,
                longitude = fix.longitude,
                direction = next.name,
                trainStationId = cachedTrainStationId,
                tramRouteId = cachedTramRouteId,
                busRouteId = cachedBusRouteId,
            )
        }
        if (cached != null) {
            applyTransitBoard(cached)
        }
        viewModelScope.launch(Dispatchers.IO) {
            dataStore.edit { it[MelbournePreferences.DIRECTION] = next.name }
        }
    }

    fun refresh(force: Boolean = true) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    updating = true,
                    locationUnavailable = false,
                    status = "updating",
                )
            }
            withContext(Dispatchers.IO) {
                loadPreferences()
                applyCachedWeather()
            }
            if (!permissionGranted()) {
                _uiState.update {
                    it.copy(updating = false, permissionNeeded = true, status = "location permission needed")
                }
                return@launch
            }
            _uiState.update { it.copy(permissionNeeded = false) }
            val fix = withContext(Dispatchers.IO) { awaitFix() }
            if (fix == null) {
                lastFix = null
                _uiState.update {
                    it.copy(
                        updating = false,
                        locationUnavailable = true,
                        status = "location unavailable",
                    )
                }
                return@launch
            }
            lastFix = fix
            var scheduledOnly = false
            withContext(Dispatchers.IO) {
                ensureCacheLoaded()
                applyCachedTransit(fix)
                scheduledOnly = recomputeTransit(fix)
                recomputeWeather(fix)
            }
            _uiState.update {
                it.copy(
                    updating = false,
                    locationUnavailable = false,
                    status = if (scheduledOnly) "scheduled" else null,
                )
            }
        }
    }

    private var lastFix: GpsFix? = null
    private var cachedTrainStationId: String? = null
    private var cachedTramRouteId: String? = null
    private var cachedBusRouteId: String? = null

    private fun startLease() {
        if (leaseJob?.isActive == true) return
        leaseJob = viewModelScope.launch {
            while (isActive) {
                runCatching { requestLocationUpdates() }
                delay(LocationFixes.RENEW_INTERVAL)
            }
        }
    }

    private suspend fun loadPreferences() {
        val prefs = dataStore.data.first()
        val units = unitSystemFromStorage(prefs[MelbournePreferences.UNITS])
        val direction = when (prefs[MelbournePreferences.DIRECTION]) {
            TravelDirection.Outbound.name -> TravelDirection.Outbound
            else -> TravelDirection.Inbound
        }
        _uiState.update { it.copy(units = units, direction = direction) }
    }

    private suspend fun recomputeTransit(fix: GpsFix): Boolean {
        val prefs = dataStore.data.first()
        val home = HomePreferences(
            trainStationId = prefs[MelbournePreferences.HOME_TRAIN_STATION],
            tramRouteId = prefs[MelbournePreferences.HOME_TRAM_ROUTE],
            busRouteId = prefs[MelbournePreferences.HOME_BUS_ROUTE],
        )
        cachedTrainStationId = home.trainStationId
        cachedTramRouteId = home.tramRouteId
        cachedBusRouteId = home.busRouteId
        val plan = RealtimeRefresh.plan(
            cache = transitCache,
            latitude = fix.latitude,
            longitude = fix.longitude,
            home = home,
            chosenStopIds = emptyList(),
            stopIds = stopIdMap,
            nowMillis = System.currentTimeMillis(),
            hasKey = transitClient.hasKey,
        )
        if (plan.useCachedRealtime) {
            val cached = transitCache.get(
                latitude = fix.latitude,
                longitude = fix.longitude,
                direction = _uiState.value.direction.name,
                trainStationId = home.trainStationId,
                tramRouteId = home.tramRouteId,
                busRouteId = home.busRouteId,
            )
            if (cached != null) {
                applyTransitBoard(cached)
                return false
            }
        }
        val transit = store ?: openStore().also { store = it }
        val now = ZonedDateTime.now(MELBOURNE)
        val here = LatLon(fix.latitude, fix.longitude)
        var inboundModes = planDirectionModes(transit, here, home, TravelDirection.Inbound, now)
        var outboundModes = planDirectionModes(transit, here, home, TravelDirection.Outbound, now)
        var live = false
        var fetchedAt: Long? = null
        if (transitClient.hasKey) {
            val overlay = overlayRealtime(here, home, inboundModes, outboundModes)
            inboundModes = overlay.inbound
            outboundModes = overlay.outbound
            live = overlay.live
            fetchedAt = overlay.fetchedAtMillis
            persistTransitState()
        }
        val inbound = boardsFromModes(inboundModes, TravelDirection.Inbound)
        val outbound = boardsFromModes(outboundModes, TravelDirection.Outbound)
        transitCache.put(
            latitude = fix.latitude,
            longitude = fix.longitude,
            direction = TravelDirection.Inbound.name,
            trainStationId = home.trainStationId,
            tramRouteId = home.tramRouteId,
            busRouteId = home.busRouteId,
            board = inbound,
            realtimeFetchedAtMillis = fetchedAt,
        )
        transitCache.put(
            latitude = fix.latitude,
            longitude = fix.longitude,
            direction = TravelDirection.Outbound.name,
            trainStationId = home.trainStationId,
            tramRouteId = home.tramRouteId,
            busRouteId = home.busRouteId,
            board = outbound,
            realtimeFetchedAtMillis = fetchedAt,
        )
        applyTransitBoard(if (_uiState.value.direction == TravelDirection.Outbound) outbound else inbound)
        dataStore.edit { it[MelbournePreferences.TRANSIT_CACHE] = transitCache.encode() }
        return transitClient.hasKey && !live
    }

    private data class DirectionModes(
        val train: ModeBoard,
        val tram: ModeBoard,
        val bus: ModeBoard,
    )

    private data class OverlayResult(
        val inbound: DirectionModes,
        val outbound: DirectionModes,
        val live: Boolean,
        val fetchedAtMillis: Long?,
    )

    private fun planDirectionModes(
        transit: TransitStore,
        here: LatLon,
        home: HomePreferences,
        direction: TravelDirection,
        now: ZonedDateTime,
    ): DirectionModes {
        return DirectionModes(
            train = planModeBoard(transit, TransitMode.Train, here, home, direction, now.toLocalDate(), now.toLocalTime()),
            tram = planModeBoard(transit, TransitMode.Tram, here, home, direction, now.toLocalDate(), now.toLocalTime()),
            bus = planModeBoard(transit, TransitMode.Bus, here, home, direction, now.toLocalDate(), now.toLocalTime()),
        )
    }

    private fun boardsFromModes(modes: DirectionModes, direction: TravelDirection): CachedTransitBoard {
        val train = modes.train
        val tram = modes.tram
        val bus = modes.bus
        return CachedTransitBoard(
            trainName = train.stop?.let(::displayStopName) ?: "—",
            trainLine = train.lineLabel.orEmpty(),
            trainDestination = trainDestinationName(train.lineLabel, direction),
            trainTimes = train.times,
            tramRoute = tram.routeLabel ?: "tram",
            tramStop = tram.lineLabel.orEmpty(),
            tramPlace = boardPlaceName(tram.mode, tram.stop),
            tramTimes = tram.times,
            busRoute = bus.routeLabel ?: "bus",
            busStop = bus.lineLabel.orEmpty(),
            busPlace = boardPlaceName(bus.mode, bus.stop),
            busTimes = bus.times,
        )
    }

    private suspend fun overlayRealtime(
        here: LatLon,
        home: HomePreferences,
        inbound: DirectionModes,
        outbound: DirectionModes,
    ): OverlayResult {
        val chosen = listOfNotNull(
            inbound.train.stop,
            inbound.tram.stop,
            inbound.bus.stop,
            outbound.train.stop,
            outbound.tram.stop,
            outbound.bus.stop,
        ).distinctBy { it.stopId }
        val missing = chosen.filter { stopIdMap.globalId(it.stopId).isNullOrBlank() }
        if (missing.isNotEmpty()) {
            val radius = chosen.maxOfOrNull { stop ->
                Geo.distanceMeters(here, stop.latLon()).toInt() + 80
            }?.coerceIn(150, 1500) ?: 1500
            val nearby = transitClient.nearbyStops(here.latitude, here.longitude, radius).orEmpty()
            missing.forEach { stop ->
                TransitStopMapper.map(stop, nearby)?.let { globalId ->
                    stopIdMap = stopIdMap.plus(stop.stopId, globalId)
                }
            }
        }
        val globalIds = chosen.mapNotNull { stopIdMap.globalId(it.stopId) }.distinct()
        val departures = if (globalIds.isEmpty()) {
            emptyList()
        } else {
            transitClient.stopDepartures(globalIds).orEmpty()
        }
        val now = Instant.now()
        val inboundMerged = mergeDirection(inbound, TravelDirection.Inbound, departures, now)
        val outboundMerged = mergeDirection(outbound, TravelDirection.Outbound, departures, now)
        val live = inboundMerged.live || outboundMerged.live
        return OverlayResult(
            inbound = inboundMerged.modes,
            outbound = outboundMerged.modes,
            live = live,
            fetchedAtMillis = if (departures.isNotEmpty()) now.toEpochMilli() else null,
        )
    }

    private data class MergedDirection(val modes: DirectionModes, val live: Boolean)

    private fun mergeDirection(
        modes: DirectionModes,
        direction: TravelDirection,
        departures: List<TransitRouteDeparture>,
        now: Instant,
    ): MergedDirection {
        val train = RealtimeBoardMerger.overlay(
            scheduled = modes.train,
            departures = departures,
            globalStopId = modes.train.stop?.stopId?.let(stopIdMap::globalId),
            homeRouteShortName = null,
            direction = direction,
            destinationName = trainDestinationName(modes.train.lineLabel, direction).ifBlank { null },
            now = now,
        )
        val tramRoute = modes.tram.routeLabel?.substringBefore(" ")
        val busRoute = modes.bus.routeLabel?.substringBefore(" ")
        val tram = RealtimeBoardMerger.overlay(
            scheduled = modes.tram,
            departures = departures,
            globalStopId = modes.tram.stop?.stopId?.let(stopIdMap::globalId),
            homeRouteShortName = tramRoute,
            direction = direction,
            destinationName = modes.tram.lineLabel,
            now = now,
        )
        val bus = RealtimeBoardMerger.overlay(
            scheduled = modes.bus,
            departures = departures,
            globalStopId = modes.bus.stop?.stopId?.let(stopIdMap::globalId),
            homeRouteShortName = busRoute,
            direction = direction,
            destinationName = modes.bus.lineLabel,
            now = now,
        )
        return MergedDirection(
            modes = DirectionModes(train.board, tram.board, bus.board),
            live = train.live || tram.live || bus.live,
        )
    }

    private suspend fun persistTransitState() {
        dataStore.edit { prefs ->
            prefs[MelbournePreferences.TRANSIT_QUOTA] = encodeQuota(quotaStore)
            prefs[MelbournePreferences.TRANSIT_STOP_MAP] = stopIdMap.encode()
        }
    }

    private suspend fun ensureCacheLoaded() {
        if (cacheLoaded) return
        val prefs = dataStore.data.first()
        transitCache.decode(prefs[MelbournePreferences.TRANSIT_CACHE])
        val loadedQuota = decodeQuota(prefs[MelbournePreferences.TRANSIT_QUOTA])
        quotaStore.monthKey = loadedQuota.monthKey
        quotaStore.monthCount = loadedQuota.monthCount
        stopIdMap = StopIdMap.decode(prefs[MelbournePreferences.TRANSIT_STOP_MAP])
        cacheLoaded = true
    }

    private suspend fun applyCachedTransit(fix: GpsFix) {
        val prefs = dataStore.data.first()
        cachedTrainStationId = prefs[MelbournePreferences.HOME_TRAIN_STATION]
        cachedTramRouteId = prefs[MelbournePreferences.HOME_TRAM_ROUTE]
        cachedBusRouteId = prefs[MelbournePreferences.HOME_BUS_ROUTE]
        val cached = transitCache.get(
            latitude = fix.latitude,
            longitude = fix.longitude,
            direction = _uiState.value.direction.name,
            trainStationId = cachedTrainStationId,
            tramRouteId = cachedTramRouteId,
            busRouteId = cachedBusRouteId,
        ) ?: return
        applyTransitBoard(cached)
    }

    private fun applyTransitBoard(board: CachedTransitBoard) {
        _uiState.update {
            it.copy(
                trainName = board.trainName,
                trainLine = board.trainLine,
                trainDestination = board.trainDestination,
                trainTimes = board.trainTimes,
                tramRoute = board.tramRoute,
                tramStop = board.tramStop,
                tramPlace = board.tramPlace,
                tramTimes = board.tramTimes,
                busRoute = board.busRoute,
                busStop = board.busStop,
                busPlace = board.busPlace,
                busTimes = board.busTimes,
            )
        }
    }

    private suspend fun applyCachedWeather() {
        weatherCacheLoaded = true
        val weather = weatherRefresh.cachedWeather(Instant.now()) ?: return
        applyWeather(weather, _uiState.value.units)
    }

    private suspend fun recomputeWeather(fix: GpsFix) {
        val weather = weatherRefresh.refresh(fix.latitude, fix.longitude, Instant.now())
        if (weather != null) {
            applyWeather(weather, _uiState.value.units)
            return
        }
        if (!weatherCacheLoaded) {
            applyCachedWeather()
        }
        if (_uiState.value.nowWeather == weatherCells(null, null, null, null) &&
            _uiState.value.forecastWeather == weatherCells(null, null, null, null)
        ) {
            applyWeather(null, _uiState.value.units)
        }
    }

    private fun applyWeather(weather: MelbourneWeather?, units: UnitSystem) {
        if (weather == null) {
            _uiState.update {
                it.copy(
                    nowWeather = weatherCells(null, null, null, null),
                    forecastWeather = weatherCells(null, null, null, null),
                )
            }
            return
        }
        val cells = weatherCellsFor(weather, units)
        _uiState.update {
            it.copy(
                nowWeather = cells.first,
                forecastWeather = cells.second,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        weatherClient.close()
        arpansaClient.close()
        transitHttp.close()
    }
}
