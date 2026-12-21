package com.jhellerstedt.melbourne.transit

import com.jhellerstedt.melbourne.gtfs.ModeBoard
import com.jhellerstedt.melbourne.gtfs.TravelDirection
import com.jhellerstedt.melbourne.gtfs.formatDepartureMinutes
import java.time.Instant

private const val STALE_REALTIME_SECONDS = 5 * 60L

data class MergedModeBoard(
    val board: ModeBoard,
    val live: Boolean,
)

object RealtimeBoardMerger {
    fun overlay(
        scheduled: ModeBoard,
        departures: List<TransitRouteDeparture>,
        globalStopId: String?,
        homeRouteShortName: String?,
        direction: TravelDirection,
        destinationName: String?,
        now: Instant,
    ): MergedModeBoard {
        if (globalStopId.isNullOrBlank()) return MergedModeBoard(scheduled, live = false)
        val matching = departures.filter { departure ->
            departure.globalStopId == globalStopId &&
                (departure.routeType == null || departure.routeType == scheduled.mode.code) &&
                (homeRouteShortName.isNullOrBlank() || departure.routeShortName.equals(homeRouteShortName, ignoreCase = true))
        }
        val liveItems = matching.flatMap { it.items }
            .filter { item -> usable(item, destinationName, now) }
            .sortedBy { it.departureTime }
        if (liveItems.isEmpty()) return MergedModeBoard(scheduled, live = false)
        val liveTimes = liveItems.take(2).map { item ->
            formatDepartureMinutes(((item.departureTime - now.epochSecond) / 60).toInt().coerceAtLeast(0))
        }
        val times = listOf(
            liveTimes.getOrElse(0) { scheduled.times.getOrElse(0) { "-" } },
            liveTimes.getOrElse(1) { scheduled.times.getOrElse(1) { "-" } },
        )
        return MergedModeBoard(scheduled.copy(times = times), live = true)
    }

    private fun usable(item: TransitScheduleItem, destinationName: String?, now: Instant): Boolean {
        if (item.isCancelled) return false
        if (!item.isRealTime) return false
        if (item.departureTime < now.epochSecond) return false
        val updated = item.rtUpdatedAt
        if (updated != null && now.epochSecond - updated > STALE_REALTIME_SECONDS) return false
        if (!destinationName.isNullOrBlank() && item.headsign.isNotBlank()) {
            val headsign = item.headsign.lowercase()
            val destination = destinationName.lowercase()
            if (destination !in headsign && headsign !in destination) return false
        }
        return true
    }
}
