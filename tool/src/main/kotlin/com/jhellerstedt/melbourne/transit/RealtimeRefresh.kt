package com.jhellerstedt.melbourne.transit

import com.jhellerstedt.melbourne.gtfs.HomePreferences
import com.jhellerstedt.melbourne.gtfs.TransitResultCache

const val REALTIME_FRESH_MS = 60_000L

data class RealtimeRefreshPlan(
    val transitCalls: Int,
    val useCachedRealtime: Boolean,
    val needsMapping: Boolean,
)

object RealtimeRefresh {
    fun plan(
        cache: TransitResultCache,
        latitude: Double,
        longitude: Double,
        home: HomePreferences,
        chosenStopIds: List<String>,
        stopIds: StopIdMap,
        nowMillis: Long,
        hasKey: Boolean,
    ): RealtimeRefreshPlan {
        if (!hasKey) {
            return RealtimeRefreshPlan(transitCalls = 0, useCachedRealtime = false, needsMapping = false)
        }
        val fetchedAt = cache.realtimeFetchedAt(
            latitude = latitude,
            longitude = longitude,
            trainStationId = home.trainStationId,
            tramRouteId = home.tramRouteId,
            busRouteId = home.busRouteId,
        )
        if (fetchedAt != null && nowMillis - fetchedAt < REALTIME_FRESH_MS) {
            return RealtimeRefreshPlan(transitCalls = 0, useCachedRealtime = true, needsMapping = false)
        }
        val missing = chosenStopIds.filter { stopIds.globalId(it).isNullOrBlank() }
        return if (missing.isEmpty() && chosenStopIds.isNotEmpty()) {
            RealtimeRefreshPlan(transitCalls = 1, useCachedRealtime = false, needsMapping = false)
        } else {
            RealtimeRefreshPlan(transitCalls = 2, useCachedRealtime = false, needsMapping = true)
        }
    }

    fun toggleCalls(): Int = 0
}
