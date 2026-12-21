package com.jhellerstedt.melbourne.ui

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.jhellerstedt.melbourne.gtfs.SqliteTransitStore
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@InitialScreen
class HomeScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, HomeViewModel>(sealedActivity) {

    override val viewModelClass: Class<HomeViewModel>
        get() = HomeViewModel::class.java

    override fun createViewModel(): HomeViewModel {
        val filesDir = lightContext.filesDir
        val gzipBytes = lazy { lightContext.readAsset("gtfs/melbourne-metro.bin") }
        return HomeViewModel(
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
        val permissionLauncher = rememberPermissionRequestLauncher(Manifest.permission.ACCESS_FINE_LOCATION)

        LaunchedEffect(state.permissionNeeded) {
            if (state.permissionNeeded) {
                permissionLauncher?.launch()
            }
        }

        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.5f.gridUnitsAsDp()),
                ) {
                    WeatherBox(state)
                    DirectionToggle(
                        direction = state.direction,
                        onToggle = viewModel::toggleDirection,
                    )
                    TransitGroup(
                        title = state.trainName,
                        subtitle = null,
                        times = state.trainTimes,
                    )
                    TransitGroup(
                        title = state.tramRoute,
                        subtitle = state.tramStop,
                        times = state.tramTimes,
                    )
                    TransitGroup(
                        title = state.busRoute,
                        subtitle = state.busStop,
                        times = state.busTimes,
                    )
                    state.status?.let { message ->
                        LightText(
                            text = message,
                            variant = LightTextVariant.Detail,
                            align = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 0.5f.gridUnitsAsDp()),
                        )
                    }
                }
                LightBottomBar(
                    items = listOf(
                        LightBarButton.LightIcon(
                            icon = LightIcons.SETTINGS,
                            onClick = {
                                navigateTo({ activity -> SettingsScreen(activity) })
                            },
                            contentDescription = "Settings",
                        ),
                        LightBarButton.LightIcon(
                            icon = LightIcons.REFRESH,
                            onClick = { viewModel.refresh(force = true) },
                            contentDescription = "Refresh",
                        ),
                        null,
                    ),
                )
            }
        }
    }
}

@Composable
private fun WeatherBox(state: HomeUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 0.75f.gridUnitsAsDp()),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightText(
            text = state.currentTemp,
            variant = LightTextVariant.Title,
        )
        Column(horizontalAlignment = Alignment.End) {
            LightText(text = "wind ${state.currentWind}", variant = LightTextVariant.Detail)
            LightText(text = "next ${state.nextHourTemp}", variant = LightTextVariant.Detail)
            LightText(text = state.rainLine, variant = LightTextVariant.Copy)
            LightText(text = state.uvLine, variant = LightTextVariant.Copy)
            LightText(text = state.windLine, variant = LightTextVariant.Copy)
        }
    }
}

@Composable
private fun DirectionToggle(
    direction: TravelDirection,
    onToggle: () -> Unit,
) {
    val inbound = if (direction == TravelDirection.Inbound) "INBOUND" else "inbound"
    val outbound = if (direction == TravelDirection.Outbound) "OUTBOUND" else "outbound"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(onClick = onToggle)
            .padding(vertical = 0.5f.gridUnitsAsDp()),
        contentAlignment = Alignment.Center,
    ) {
        LightText(
            text = "$inbound / $outbound",
            variant = LightTextVariant.Copy,
            align = TextAlign.Center,
        )
    }
}

@Composable
private fun TransitGroup(
    title: String,
    subtitle: String?,
    times: List<String>,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 0.6f.gridUnitsAsDp()),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 0.5f.gridUnitsAsDp())) {
            LightText(
                text = title,
                variant = LightTextVariant.Copy,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                LightText(
                    text = subtitle,
                    variant = LightTextVariant.Detail,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            LightText(text = times.getOrElse(0) { "-" }, variant = LightTextVariant.Copy)
            LightText(text = times.getOrElse(1) { "-" }, variant = LightTextVariant.Copy)
        }
    }
}
