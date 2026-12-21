package com.jhellerstedt.melbourne.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.jhellerstedt.melbourne.gtfs.SqliteTransitStore
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, SettingsViewModel>(sealedActivity) {

    override val viewModelClass: Class<SettingsViewModel>
        get() = SettingsViewModel::class.java

    override fun createViewModel(): SettingsViewModel {
        val filesDir = lightContext.filesDir
        val gzipBytes = lazy { lightContext.readAsset("gtfs/melbourne-metro.bin") }
        return SettingsViewModel(
            dataStore = lightContext.dataStore,
            openStore = {
                withContext(Dispatchers.IO) {
                    val dbFile = File(filesDir, "gtfs/melbourne-metro.db")
                    SqliteTransitStore.ensureUnpacked(gzipBytes.value, dbFile)
                    SqliteTransitStore.open(dbFile)
                }
            },
        )
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val state by viewModel.uiState.collectAsState()
        val scope = rememberCoroutineScope()
        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(
                        icon = LightIcons.BACK,
                        onClick = { goBack() },
                    ),
                    center = LightTopBarCenter.Text("Settings"),
                    modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 1f.gridUnitsAsDp()),
                ) {
                    SettingRow("Units", state.unitsLabel, viewModel::toggleUnits)
                    SettingRow("Home train station", state.trainLabel) {
                        scope.launch {
                            val items = viewModel.trainItems()
                            navigateTo({ activity ->
                                PickerScreen(activity, "Train station", items)
                            }) { id -> viewModel.saveTrain(id) }
                        }
                    }
                    SettingRow("Home tram route", state.tramLabel) {
                        scope.launch {
                            val items = viewModel.tramItems()
                            navigateTo({ activity ->
                                PickerScreen(activity, "Tram route", items)
                            }) { id -> viewModel.saveTram(id) }
                        }
                    }
                    SettingRow("Home bus route", state.busLabel) {
                        scope.launch {
                            val items = viewModel.busItems()
                            navigateTo({ activity ->
                                PickerScreen(activity, "Bus route", items)
                            }) { id -> viewModel.saveBus(id) }
                        }
                    }
                    LightText(
                        text = "Weather from the Bureau of Meteorology. Timetables from Transport Victoria GTFS, CC BY 4.0. GPS stays on the phone; BOM is contacted for the current point.",
                        variant = LightTextVariant.Detail,
                        modifier = Modifier.padding(top = 1f.gridUnitsAsDp()),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(vertical = 0.75f.gridUnitsAsDp()),
    ) {
        LightText(text = label, variant = LightTextVariant.Detail)
        LightText(text = value, variant = LightTextVariant.Heading)
    }
}
