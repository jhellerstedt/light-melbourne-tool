package com.jhellerstedt.melbourne.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import com.jhellerstedt.melbourne.gtfs.TransitMode
import com.jhellerstedt.melbourne.gtfs.TransitStore
import com.jhellerstedt.melbourne.gtfs.displayStopName
import com.jhellerstedt.melbourne.settings.MelbournePreferences
import com.jhellerstedt.melbourne.weather.UnitSystem
import com.jhellerstedt.melbourne.weather.displayLabel
import com.jhellerstedt.melbourne.weather.storageValue
import com.jhellerstedt.melbourne.weather.unitSystemFromStorage
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SimpleLightScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val unitsLabel: String = "Metric",
    val trainLabel: String = "None",
    val tramLabel: String = "None",
    val busLabel: String = "None",
)

data class PickerItem(
    val id: String,
    val label: String,
)

class SettingsViewModel(
    private val dataStore: DataStore<Preferences>,
    private val openStore: suspend () -> TransitStore,
) : LightViewModel<Unit>() {
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()
    private var store: TransitStore? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        viewModelScope.launch(Dispatchers.IO) { reload() }
    }

    fun toggleUnits() {
        viewModelScope.launch(Dispatchers.IO) {
            val prefs = dataStore.data.first()
            val next = when (unitSystemFromStorage(prefs[MelbournePreferences.UNITS])) {
                UnitSystem.Metric -> UnitSystem.Imperial
                UnitSystem.Imperial -> UnitSystem.Metric
            }
            dataStore.edit { it[MelbournePreferences.UNITS] = next.storageValue() }
            reload()
        }
    }

    suspend fun trainItems(): List<PickerItem> {
        val transit = store()
        return transit.boardableStops(TransitMode.Train)
            .sortedBy { it.name }
            .map { PickerItem(it.stopId, displayStopName(it)) }
    }

    suspend fun tramItems(): List<PickerItem> {
        val transit = store()
        return transit.routes(TransitMode.Tram).map {
            PickerItem(it.routeId, it.shortName.ifBlank { it.longName })
        }
    }

    suspend fun busItems(): List<PickerItem> {
        val transit = store()
        return transit.routes(TransitMode.Bus).map {
            val short = it.shortName.ifBlank { it.longName }
            val label = if (it.longName.isBlank() || it.longName == short) short else "$short  ${it.longName}"
            PickerItem(it.routeId, label)
        }
    }

    fun saveTrain(id: String?) {
        save(MelbournePreferences.HOME_TRAIN_STATION, id)
    }

    fun saveTram(id: String?) {
        save(MelbournePreferences.HOME_TRAM_ROUTE, id)
    }

    fun saveBus(id: String?) {
        save(MelbournePreferences.HOME_BUS_ROUTE, id)
    }

    private fun save(key: androidx.datastore.preferences.core.Preferences.Key<String>, id: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            dataStore.edit { prefs ->
                if (id.isNullOrBlank()) prefs.remove(key) else prefs[key] = id
            }
            reload()
        }
    }

    private suspend fun store(): TransitStore = store ?: openStore().also { store = it }

    private suspend fun reload() {
        val transit = store()
        val prefs = dataStore.data.first()
        val units = unitSystemFromStorage(prefs[MelbournePreferences.UNITS])
        val trainId = prefs[MelbournePreferences.HOME_TRAIN_STATION]
        val tramId = prefs[MelbournePreferences.HOME_TRAM_ROUTE]
        val busId = prefs[MelbournePreferences.HOME_BUS_ROUTE]
        _uiState.update {
            SettingsUiState(
                unitsLabel = units.displayLabel(),
                trainLabel = trainId?.let { id ->
                    transit.boardableStops(TransitMode.Train).firstOrNull { stop -> stop.stopId == id }
                        ?.let(::displayStopName)
                } ?: "None",
                tramLabel = tramId?.let { id ->
                    transit.routes(TransitMode.Tram).firstOrNull { route -> route.routeId == id }?.shortName
                } ?: "None",
                busLabel = busId?.let { id ->
                    transit.routes(TransitMode.Bus).firstOrNull { route -> route.routeId == id }?.shortName
                } ?: "None",
            )
        }
    }
}
