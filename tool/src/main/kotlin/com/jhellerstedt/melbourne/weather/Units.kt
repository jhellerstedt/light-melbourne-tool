package com.jhellerstedt.melbourne.weather

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val MELBOURNE = ZoneId.of("Australia/Melbourne")
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

fun weatherClockLabels(now: ZonedDateTime = ZonedDateTime.now(MELBOURNE)): Pair<String, String> {
    val melbourne = now.withZoneSameInstant(MELBOURNE)
    return melbourne.format(CLOCK) to melbourne.plusHours(3).format(CLOCK)
}

enum class UnitSystem {
    Metric,
    Imperial,
}

fun unitSystemFromStorage(value: String?): UnitSystem = when (value) {
    "imperial" -> UnitSystem.Imperial
    else -> UnitSystem.Metric
}

fun UnitSystem.storageValue(): String = when (this) {
    UnitSystem.Metric -> "metric"
    UnitSystem.Imperial -> "imperial"
}

fun UnitSystem.displayLabel(): String = when (this) {
    UnitSystem.Metric -> "Metric"
    UnitSystem.Imperial -> "Imperial"
}

fun formatTemperature(celsius: Double, units: UnitSystem): String {
    val value = when (units) {
        UnitSystem.Metric -> celsius
        UnitSystem.Imperial -> celsius * 9.0 / 5.0 + 32.0
    }
    return "${value.roundToInt()}°"
}

fun formatWindKmh(metersPerSecond: Double, units: UnitSystem): String {
    val kmh = metersPerSecond * 3.6
    return when (units) {
        UnitSystem.Metric -> "${kmh.roundToInt()}kph"
        UnitSystem.Imperial -> "${(kmh * 0.621371).roundToInt()}mph"
    }
}

fun formatRainChance(percent: Double): String = "${percent.roundToInt()}%"

fun formatRainMm(millimetres: Double): String = "${millimetres.roundToInt()}mm"

fun formatUv(code: Double): String = code.roundToInt().toString()

data class WeatherCells(
    val temp: String,
    val rain: String,
    val wind: String,
    val uv: String,
) {
    fun values(): List<String> = listOf(temp, rain, wind, uv)
}

fun weatherCells(
    temp: String?,
    rain: String?,
    wind: String?,
    uv: String?,
): WeatherCells = WeatherCells(
    temp = temp ?: "—",
    rain = rain ?: "—",
    wind = wind ?: "—",
    uv = "UV ${uv ?: "—"}",
)
