package com.jhellerstedt.melbourne

import com.jhellerstedt.melbourne.location.GpsFix
import com.jhellerstedt.melbourne.location.LocationFixes
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocationFixesTest {
    private val now = 1_796_000_000_000L

    @Test
    fun rejectsStaleMissingAccuracyAndDefaultLikeFixes() {
        assertFalse(
            LocationFixes.isAcceptableFix(
                GpsFix(-37.81, 144.96, accuracyMeters = null, timestampMs = now),
                nowMs = now,
            ),
        )
        assertFalse(
            LocationFixes.isAcceptableFix(
                GpsFix(-37.81, 144.96, accuracyMeters = 12.0, timestampMs = now - 60_000L),
                nowMs = now,
            ),
        )
        assertTrue(
            LocationFixes.isAcceptableFix(
                GpsFix(-37.81, 144.96, accuracyMeters = 12.0, timestampMs = now),
                nowMs = now,
            ),
        )
    }
}
