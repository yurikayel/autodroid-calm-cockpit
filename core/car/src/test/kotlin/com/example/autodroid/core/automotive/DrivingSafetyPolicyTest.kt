package com.example.autodroid.core.automotive

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.nextDown
import kotlin.math.nextUp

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

    @Test
    fun `resolveIsDriving enforces exact IEEE-754 boundaries around speed threshold`() {
        val threshold = DrivingSafetyPolicy.DRIVING_SPEED_THRESHOLD_KMH
        val parkedSpeeds = listOf(-0.0f, 0f, Float.MIN_VALUE, threshold.nextDown(), threshold)
        val drivingSpeeds = listOf(threshold.nextUp(), Float.MAX_VALUE)
        val restrictionsCases = listOf(null, DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT)

        for (restrictions in restrictionsCases) {
            for (unknownIsDriving in listOf(false, true)) {
                for (speed in parkedSpeeds) {
                    assertFalse(
                        "speed=$speed restrictions=$restrictions unknown=$unknownIsDriving",
                        DrivingSafetyPolicy.resolveIsDriving(speed, restrictions, unknownIsDriving)
                    )
                }
                for (speed in drivingSpeeds) {
                    assertTrue(
                        "speed=$speed restrictions=$restrictions unknown=$unknownIsDriving",
                        DrivingSafetyPolicy.resolveIsDriving(speed, restrictions, unknownIsDriving)
                    )
                }
            }
        }
    }

    @Test
    fun `resolveIsDriving treats negative extremes as unknown under both policies`() {
        val unknownSpeeds = listOf(
            -Float.MIN_VALUE,
            -0.001f,
            -Float.MAX_VALUE,
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY
        )
        for (speed in unknownSpeeds) {
            assertTrue("fail-closed speed=$speed", DrivingSafetyPolicy.resolveIsDriving(speed, null, unknownIsDriving = true))
            assertFalse("fail-open speed=$speed", DrivingSafetyPolicy.resolveIsDriving(speed, null, unknownIsDriving = false))
        }
    }

    @Test
    fun `resolveIsDriving stays true when requiresDistractionOptimization is true across all boundary speeds`() {
        val restricted = UxRestrictionsSnapshot(requiresDistractionOptimization = true)
        val speeds = listOf(
            0f,
            -0.0f,
            DrivingSafetyPolicy.DRIVING_SPEED_THRESHOLD_KMH,
            null,
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            -1f
        )

        for (speed in speeds) {
            assertTrue("fail-closed speed=$speed", DrivingSafetyPolicy.resolveIsDriving(speed, restricted, unknownIsDriving = true))
            assertTrue("fail-open speed=$speed", DrivingSafetyPolicy.resolveIsDriving(speed, restricted, unknownIsDriving = false))
        }
    }

    @Test
    fun `resolveIsDriving ignores noKeyboard and content cap when distraction optimization is false`() {
        val restrictions = UxRestrictionsSnapshot(
            requiresDistractionOptimization = false,
            noKeyboard = true,
            maxCumulativeContentItems = 0
        )

        assertFalse(DrivingSafetyPolicy.resolveIsDriving(0f, restrictions, unknownIsDriving = true))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(5f, restrictions, unknownIsDriving = true))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(5.01f, restrictions, unknownIsDriving = false))
        assertTrue(DrivingSafetyPolicy.resolveIsDriving(null, restrictions, unknownIsDriving = true))
        assertFalse(DrivingSafetyPolicy.resolveIsDriving(Float.NaN, restrictions, unknownIsDriving = false))
    }

    @Test
    fun `resolveIsDriving handles combined speed and restriction state transitions`() {
        val unrestricted = DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT
        val restricted = UxRestrictionsSnapshot(requiresDistractionOptimization = true)
        val steps = listOf(
            Triple(0f, unrestricted, false to false),
            Triple(6f, unrestricted, true to true),
            Triple(0f, restricted, true to true),
            Triple(0f, unrestricted, false to false),
            Triple(Float.NaN, unrestricted, true to false),
            Triple(null, null, true to false),
            Triple(Float.NEGATIVE_INFINITY, unrestricted, true to false),
            Triple(Float.POSITIVE_INFINITY, unrestricted, true to false),
            Triple(3f, unrestricted, false to false)
        )

        for ((index, step) in steps.withIndex()) {
            val (speed, restrictions, expected) = step
            assertEquals("step $index fail-closed", expected.first, DrivingSafetyPolicy.resolveIsDriving(speed, restrictions, unknownIsDriving = true))
            assertEquals("step $index fail-open", expected.second, DrivingSafetyPolicy.resolveIsDriving(speed, restrictions, unknownIsDriving = false))
        }
    }
}
