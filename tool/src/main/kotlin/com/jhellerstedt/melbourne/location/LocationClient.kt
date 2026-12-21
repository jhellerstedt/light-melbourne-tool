package com.jhellerstedt.melbourne.location

import android.Manifest
import com.thelightphone.sdk.callRemoteServiceMethod
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.shared.getOrNull
import kotlinx.coroutines.delay

suspend fun hasFineLocationPermission(): Boolean {
    val result = checkPermission(Manifest.permission.ACCESS_FINE_LOCATION).asKotlinResult
    return result
        .map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }
        .getOrDefault(false)
}

suspend fun currentGpsFixOrNull(): GpsFix? {
    val response = callRemoteServiceMethod(LightServiceMethod.GetCurrentLocation, Unit).getOrNull()
    val lat = response?.latitude ?: return null
    val lon = response.longitude ?: return null
    return GpsFix(
        latitude = lat,
        longitude = lon,
        accuracyMeters = response.accuracyMeters,
        timestampMs = LocationFixes.normalizeTimestampMs(response.timestampMs),
    )
}

suspend fun requestLocationUpdates() {
    callRemoteServiceMethod(LightServiceMethod.RequestLocationUpdates, Unit)
}

suspend fun releaseLocationUpdates() {
    callRemoteServiceMethod(LightServiceMethod.ReleaseLocationUpdates, Unit)
}

suspend fun awaitFreshGpsFix(
    maxWaitMs: Long = LocationFixes.MAX_WAIT.inWholeMilliseconds,
    pollIntervalMs: Long = LocationFixes.POLL_INTERVAL.inWholeMilliseconds,
    nowMs: () -> Long = { System.currentTimeMillis() },
    sleep: suspend (Long) -> Unit = { delay(it) },
    fetchFix: suspend () -> GpsFix? = { currentGpsFixOrNull() },
    requestUpdates: suspend () -> Unit = { requestLocationUpdates() },
): GpsFix? {
    val startedAtMs = nowMs()
    val initial = fetchFix()
    val baseline = LocationFixes.normalizeTimestampMs(initial?.timestampMs)
        ?.takeIf { it <= startedAtMs + LocationFixes.MAX_FUTURE_SKEW.inWholeMilliseconds }
    val minTimestampMs = startedAtMs - LocationFixes.FRESHNESS_CLOCK_SKEW_TOLERANCE.inWholeMilliseconds
    requestUpdates()
    val deadline = startedAtMs + maxWaitMs
    while (true) {
        val fix = fetchFix()
        if (fix != null && LocationFixes.isAcceptableFix(
                fix = fix,
                nowMs = nowMs(),
                minTimestampMs = minTimestampMs,
                afterTimestampMs = baseline,
            )
        ) {
            return fix
        }
        val remaining = deadline - nowMs()
        if (remaining <= 0L) return null
        sleep(minOf(pollIntervalMs, remaining))
    }
}
