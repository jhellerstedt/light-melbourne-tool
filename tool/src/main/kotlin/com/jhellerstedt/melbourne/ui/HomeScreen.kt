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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.jhellerstedt.melbourne.gtfs.SharedTransitStore
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.weather.WeatherCells
import com.jhellerstedt.melbourne.weather.weatherClockLabels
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@InitialScreen
class HomeScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, HomeViewModel>(sealedActivity) {

    override val viewModelClass: Class<HomeViewModel>
        get() = HomeViewModel::class.java

    override fun createViewModel(): HomeViewModel {
        val filesDir = lightContext.filesDir
        val stationsJson = lightContext.readAsset("bom/vic-aws-stations.json").decodeToString()
        return HomeViewModel(
            dataStore = lightContext.dataStore,
            openStore = {
                withContext(Dispatchers.IO) {
                    SharedTransitStore.open(filesDir, lightContext::openAsset)
                }
            },
            stationsJson = stationsJson,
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
                        subtitle = state.trainLine,
                        place = state.trainDestination,
                        times = state.trainTimes,
                    )
                    TransitGroup(
                        title = state.tramRoute,
                        subtitle = state.tramStop,
                        place = state.tramPlace,
                        times = state.tramTimes,
                    )
                    TransitGroup(
                        title = state.busRoute,
                        subtitle = state.busStop,
                        place = state.busPlace,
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
    var labels by remember { mutableStateOf(weatherClockLabels()) }
    LaunchedEffect(Unit) {
        while (true) {
            labels = weatherClockLabels()
            delay(1_000)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 0.75f.gridUnitsAsDp()),
        verticalArrangement = Arrangement.spacedBy(0.25f.gridUnitsAsDp()),
    ) {
        WeatherLine(labels.first, state.nowWeather)
        WeatherLine(labels.second, state.forecastWeather)
    }
}

@Composable
private fun WeatherLine(prefix: String, cells: WeatherCells) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightText(
            text = prefix,
            variant = LightTextVariant.Copy,
            modifier = Modifier.width(4.2f.gridUnitsAsDp()),
            maxLines = 1,
        )
        LightText(
            text = cells.temp,
            variant = LightTextVariant.Copy,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        LightText(
            text = cells.rain,
            variant = LightTextVariant.Copy,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        LightText(
            text = cells.wind,
            variant = LightTextVariant.Copy,
            modifier = Modifier.weight(1.25f),
            maxLines = 1,
        )
        LightText(
            text = cells.uv,
            variant = LightTextVariant.Copy,
            modifier = Modifier.weight(1.25f),
            maxLines = 1,
        )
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
    place: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 0.45f.gridUnitsAsDp()),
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
            if (!place.isNullOrBlank()) {
                LightText(
                    text = place,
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
