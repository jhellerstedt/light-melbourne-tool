package com.jhellerstedt.melbourne.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import com.jhellerstedt.melbourne.geo.LatLon
import com.jhellerstedt.melbourne.gtfs.CachedTransitBoard
import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitResultCache
import com.jhellerstedt.melbourne.gtfs.TransitStore
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.displayStopName
import com.jhellerstedt.melbourne.gtfs.planModeBoard
import com.jhellerstedt.melbourne.location.GpsFix
import com.jhellerstedt.melbourne.location.LocationFixes
import com.jhellerstedt.melbourne.location.awaitFreshGpsFix
import com.jhellerstedt.melbourne.location.hasFineLocationPermission
import com.jhellerstedt.melbourne.location.releaseLocationUpdates
import com.jhellerstedt.melbourne.location.requestLocationUpdates
import com.jhellerstedt.melbourne.settings.MelbournePreferences
import com.jhellerstedt.melbourne.weather.BomWeatherClient
import com.jhellerstedt.melbourne.weather.MelbourneWeather
import com.jhellerstedt.melbourne.weather.UnitSystem
import com.jhellerstedt.melbourne.weather.formatRainChance
import com.jhellerstedt.melbourne.weather.formatRainMm
import com.jhellerstedt.melbourne.weather.formatTemperature
import com.jhellerstedt.melbourne.weather.formatUv
import com.jhellerstedt.melbourne.weather.WeatherCells
import com.jhellerstedt.melbourne.weather.formatWindKmh
import com.jhellerstedt.melbourne.weather.weatherCells
import com.jhellerstedt.melbourne.weather.parseObservationStations
import com.jhellerstedt.melbourne.weather.unitSystemFromStorage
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
    val trainTimes: List<String> = listOf("-", "-"),
    val tramRoute: String = "tram",
    val tramStop: String = "",
    val tramTimes: List<String> = listOf("-", "-"),
    val busRoute: String = "bus",
    val busStop: String = "",
    val busTimes: List<String> = listOf("-", "-"),
    val status: String? = null,
)

class HomeViewModel(
    private val dataStore: DataStore<Preferences>,
    private val openStore: suspend () -> TransitStore,
    stationsJson: String = "[]",
    private val weatherClient: BomWeatherClient = BomWeatherClient(parseObservationStations(stationsJson)),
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
            loadPreferences()
            withContext(Dispatchers.IO) {
                ensureCacheLoaded()
                applyCachedTransit(fix)
                recomputeTransit(fix)
                recomputeWeather(fix)
            }
            _uiState.update { it.copy(updating = false, locationUnavailable = false, status = null) }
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

    private suspend fun recomputeTransit(fix: GpsFix) {
        val transit = store ?: openStore().also { store = it }
        val prefs = dataStore.data.first()
        val home = HomePreferences(
            trainStationId = prefs[MelbournePreferences.HOME_TRAIN_STATION],
            tramRouteId = prefs[MelbournePreferences.HOME_TRAM_ROUTE],
            busRouteId = prefs[MelbournePreferences.HOME_BUS_ROUTE],
        )
        cachedTrainStationId = home.trainStationId
        cachedTramRouteId = home.tramRouteId
        cachedBusRouteId = home.busRouteId
        val now = ZonedDateTime.now(MELBOURNE)
        val here = LatLon(fix.latitude, fix.longitude)
        val inbound = planDirectionBoard(transit, here, home, TravelDirection.Inbound, now)
        val outbound = planDirectionBoard(transit, here, home, TravelDirection.Outbound, now)
        transitCache.put(
            latitude = fix.latitude,
            longitude = fix.longitude,
            direction = TravelDirection.Inbound.name,
            trainStationId = home.trainStationId,
            tramRouteId = home.tramRouteId,
            busRouteId = home.busRouteId,
            board = inbound,
        )
        transitCache.put(
            latitude = fix.latitude,
            longitude = fix.longitude,
            direction = TravelDirection.Outbound.name,
            trainStationId = home.trainStationId,
            tramRouteId = home.tramRouteId,
            busRouteId = home.busRouteId,
            board = outbound,
        )
        applyTransitBoard(if (_uiState.value.direction == TravelDirection.Outbound) outbound else inbound)
        dataStore.edit { it[MelbournePreferences.TRANSIT_CACHE] = transitCache.encode() }
    }

    private fun planDirectionBoard(
        transit: TransitStore,
        here: LatLon,
        home: HomePreferences,
        direction: TravelDirection,
        now: ZonedDateTime,
    ): CachedTransitBoard {
        val train = planModeBoard(transit, TransitMode.Train, here, home, direction, now.toLocalDate(), now.toLocalTime())
        val tram = planModeBoard(transit, TransitMode.Tram, here, home, direction, now.toLocalDate(), now.toLocalTime())
        val bus = planModeBoard(transit, TransitMode.Bus, here, home, direction, now.toLocalDate(), now.toLocalTime())
        return CachedTransitBoard(
            trainName = train.stop?.let(::displayStopName) ?: "—",
            trainLine = train.lineLabel.orEmpty(),
            trainTimes = train.times,
            tramRoute = tram.routeLabel ?: "tram",
            tramStop = tram.lineLabel.orEmpty(),
            tramTimes = tram.times,
            busRoute = bus.routeLabel ?: "bus",
            busStop = bus.lineLabel.orEmpty(),
            busTimes = bus.times,
        )
    }

    private suspend fun ensureCacheLoaded() {
        if (cacheLoaded) return
        transitCache.decode(dataStore.data.first()[MelbournePreferences.TRANSIT_CACHE])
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
                trainTimes = board.trainTimes,
                tramRoute = board.tramRoute,
                tramStop = board.tramStop,
                tramTimes = board.tramTimes,
                busRoute = board.busRoute,
                busStop = board.busStop,
                busTimes = board.busTimes,
            )
        }
    }

    private suspend fun recomputeWeather(fix: GpsFix) {
        val weather = runCatching {
            weatherClient.fetch(fix.latitude, fix.longitude)
        }.getOrNull()
        applyWeather(weather, _uiState.value.units)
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
        _uiState.update {
            it.copy(
                nowWeather = weatherCells(
                    temp = weather.currentTempC?.let { value -> formatTemperature(value, units) },
                    rain = weather.currentRainMm?.let(::formatRainMm),
                    wind = weather.currentWindMps?.let { value -> formatWindKmh(value, units) },
                    uv = weather.currentUvClearSky?.let(::formatUv),
                ),
                forecastWeather = weatherCells(
                    temp = weather.nextHourTempC?.let { value -> formatTemperature(value, units) },
                    rain = weather.rainChance3hPercent?.let(::formatRainChance),
                    wind = weather.nextHourWindMps?.let { value -> formatWindKmh(value, units) },
                    uv = weather.uvClearSky?.let(::formatUv),
                ),
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        weatherClient.close()
    }
}
