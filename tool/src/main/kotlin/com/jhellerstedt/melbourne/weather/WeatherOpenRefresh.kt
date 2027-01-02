package com.jhellerstedt.melbourne.weather

import java.time.Instant

class WeatherOpenRefresh(
    private val loadEncoded: suspend () -> String?,
    private val saveEncoded: suspend (String) -> Unit,
    private val fetchSnapshot: suspend (latitude: Double, longitude: Double, now: Instant) -> BomForecastSnapshot?,
    private val fetchArpansa: suspend () -> ArpansaReading?,
) {
    suspend fun cachedWeather(now: Instant): MelbourneWeather? {
        val cache = WeatherForecastCache.decode(loadEncoded()) ?: return null
        if (!cache.canShow(now)) return null
        return cache.weatherAt(now)
    }

    suspend fun refresh(
        latitude: Double,
        longitude: Double,
        now: Instant,
    ): MelbourneWeather? {
        val snapshot = runCatching { fetchSnapshot(latitude, longitude, now) }.getOrNull() ?: return null
        val arpansa = runCatching { fetchArpansa() }.getOrNull()
        val cache = WeatherForecastCache.fromSnapshot(
            snapshot = snapshot,
            arpansa = arpansa,
            latitude = latitude,
            longitude = longitude,
            now = now,
        )
        saveEncoded(cache.encode())
        return cache.weatherAt(now)
    }

    suspend fun openThenRefresh(
        latitude: Double,
        longitude: Double,
        now: Instant,
        onWeather: (MelbourneWeather) -> Unit,
    ): MelbourneWeather? {
        cachedWeather(now)?.let(onWeather)
        val fresh = refresh(latitude, longitude, now) ?: return cachedWeather(now)
        onWeather(fresh)
        return fresh
    }
}
