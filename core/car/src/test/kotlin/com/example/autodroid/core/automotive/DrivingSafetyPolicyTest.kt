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
        val restrictionsCases = listOf(null, DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT)
        val policies = listOf(UnknownSpeedPolicy.TREAT_AS_DRIVING, UnknownSpeedPolicy.TREAT_AS_PARKED)

        for (restrictions in restrictionsCases) {
            for (policy in policies) {
                val unknownIsDriving = policy == UnknownSpeedPolicy.TREAT_AS_DRIVING
                assertFalse("0f ($policy)", DrivingSafetyPolicy.resolveIsDriving(0f, restrictions, unknownIsDriving))
                assertFalse("5f ($policy)", DrivingSafetyPolicy.resolveIsDriving(5f, restrictions, unknownIsDriving))
                assertTrue("5.01f ($policy)", DrivingSafetyPolicy.resolveIsDriving(5.01f, restrictions, unknownIsDriving))
            }
        }
    }

    @Test
    fun `resolveIsDriving treats non-finite and negative speeds as unknown under both policies`() {
        val unknownSpeeds = listOf(null, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f)
        val restrictionsCases = listOf(null, DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT)

        for (speed in unknownSpeeds) {
            for (restrictions in restrictionsCases) {
                assertTrue(
                    "speed=$speed restrictions=$restrictions fail-closed",
                    DrivingSafetyPolicy.resolveIsDriving(speed, restrictions, unknownIsDriving = true)
                )
                assertFalse(
                    "speed=$speed restrictions=$restrictions fail-open",
                    DrivingSafetyPolicy.resolveIsDriving(speed, restrictions, unknownIsDriving = false)
                )
            }
        }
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
