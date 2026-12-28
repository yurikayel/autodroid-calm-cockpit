package com.example.autodroid.core.automotive

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingSafetyPolicyTest {

    @Test
    fun `UnknownSpeedPolicy fails open only for fake telemetry on non-automotive devices`() {
        assertEquals(
            UnknownSpeedPolicy.TREAT_AS_PARKED,
            UnknownSpeedPolicy.select(isAutomotiveDevice = false, usesCarTelemetry = false)
        )
        assertEquals(
            UnknownSpeedPolicy.TREAT_AS_DRIVING,
            UnknownSpeedPolicy.select(isAutomotiveDevice = true, usesCarTelemetry = false)
        )
        assertEquals(
            UnknownSpeedPolicy.TREAT_AS_DRIVING,
            UnknownSpeedPolicy.select(isAutomotiveDevice = false, usesCarTelemetry = true)
        )
        assertEquals(
            UnknownSpeedPolicy.TREAT_AS_DRIVING,
            UnknownSpeedPolicy.select(isAutomotiveDevice = true, usesCarTelemetry = true)
        )
    }

    @Test
    fun `resolveIsDriving forces driving when platform requires distraction optimization`() {
        val restricted = UxRestrictionsSnapshot(requiresDistractionOptimization = true)

        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 0f, restrictions = restricted, unknownIsDriving = false))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = null, restrictions = restricted, unknownIsDriving = false))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 3f, restrictions = restricted, unknownIsDriving = true))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 120f, restrictions = restricted, unknownIsDriving = false))
    }

    @Test
    fun `resolveIsDriving applies speed threshold when restrictions are null or unrestricted`() {
        val unrestricted = DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT

        assertFalse(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 0f, restrictions = null, unknownIsDriving = true))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 5f, restrictions = null, unknownIsDriving = true))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 5.01f, restrictions = null, unknownIsDriving = false))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(speedKmh = -1f, restrictions = unrestricted, unknownIsDriving = true))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 5f, restrictions = unrestricted, unknownIsDriving = true))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = 5.01f, restrictions = unrestricted, unknownIsDriving = false))
    }

    @Test
    fun `resolveIsDriving uses unknownIsDriving when speed is null and not platform-restricted`() {
        val unrestricted = DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT

        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = null, restrictions = null, unknownIsDriving = true))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(speedKmh = null, restrictions = null, unknownIsDriving = false))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(speedKmh = null, restrictions = unrestricted, unknownIsDriving = true))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(speedKmh = null, restrictions = unrestricted, unknownIsDriving = false))
    }

    @Test
    fun `UxRestrictionsSnapshot defaults match unrestricted unlimited contract`() {
        val snapshot = UxRestrictionsSnapshot(requiresDistractionOptimization = false)

        assertFalse(snapshot.requiresDistractionOptimization)
        assertFalse(snapshot.noKeyboard)
        assertEquals(UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS, snapshot.maxCumulativeContentItems)
        assertEquals(snapshot, DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT)
    }

    @Test
    fun `UnavailableUxRestrictionsSource emits single null and completes`() = runTest {
        val emissions = UnavailableUxRestrictionsSource.observe().toList()

        assertEquals(1, emissions.size)
        assertNull(emissions.single())
    }
}
