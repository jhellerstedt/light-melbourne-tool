package com.jhellerstedt.melbourne.location

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class GpsFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double?,
    val timestampMs: Long?,
)

object LocationFixes {
    const val ACCEPTABLE_ACCURACY_METERS = 50.0
    val MAX_FIX_AGE: Duration = 15.seconds
    val FRESHNESS_CLOCK_SKEW_TOLERANCE: Duration = 5.seconds
    val MAX_FUTURE_SKEW: Duration = 60.seconds
    val MAX_WAIT: Duration = 20.seconds
    val POLL_INTERVAL: Duration = 1.seconds
    val RENEW_INTERVAL: Duration = 20.seconds

    private const val EPOCH_SECONDS_MIN = 1_000_000_000L
    private const val EPOCH_SECONDS_MAX = 99_999_999_999L

    fun normalizeTimestampMs(rawTimestamp: Long?): Long? {
        if (rawTimestamp == null || rawTimestamp <= 0L) return null
        return if (rawTimestamp in EPOCH_SECONDS_MIN..EPOCH_SECONDS_MAX) {
            rawTimestamp * 1_000L
        } else {
            rawTimestamp
        }
    }

    fun isFreshFix(
        fix: GpsFix,
        nowMs: Long,
        maxAge: Duration = MAX_FIX_AGE,
        minTimestampMs: Long? = null,
        afterTimestampMs: Long? = null,
        maxFutureSkew: Duration = MAX_FUTURE_SKEW,
    ): Boolean {
        val fixTimeMs = normalizeTimestampMs(fix.timestampMs) ?: return false
        if (nowMs - fixTimeMs > maxAge.inWholeMilliseconds) return false
        if (fixTimeMs - nowMs > maxFutureSkew.inWholeMilliseconds) return false
        if (minTimestampMs != null && fixTimeMs < minTimestampMs) return false
        if (afterTimestampMs != null && fixTimeMs <= afterTimestampMs) return false
        return true
    }

    fun isAcceptableFix(
        fix: GpsFix,
        nowMs: Long,
        acceptableAccuracyMeters: Double = ACCEPTABLE_ACCURACY_METERS,
        minTimestampMs: Long? = null,
        afterTimestampMs: Long? = null,
    ): Boolean {
        val accuracy = fix.accuracyMeters ?: return false
        if (!accuracy.isFinite() || accuracy < 0.0 || accuracy > acceptableAccuracyMeters) {
            return false
        }
        return isFreshFix(
            fix = fix,
            nowMs = nowMs,
            minTimestampMs = minTimestampMs,
            afterTimestampMs = afterTimestampMs,
        )
    }
}
