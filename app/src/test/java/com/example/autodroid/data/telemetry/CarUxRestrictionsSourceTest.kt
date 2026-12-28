package com.example.autodroid.data.telemetry

import app.cash.turbine.test
import com.example.autodroid.core.automotive.UxRestrictionsSnapshot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarUxRestrictionsSourceTest {

    @Test
    fun `emits null without throwing on LinkageError`() = runTest {
        val source = CarUxRestrictionsSource {
            throw NoClassDefFoundError("android.car.drivingstate.CarUxRestrictionsManager")
        }

        source.observe().test {
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `emits null without throwing on RuntimeException`() = runTest {
        val source = CarUxRestrictionsSource {
            throw SecurityException("car service denied")
        }

        source.observe().test {
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `emits null when bridge returns null unsubscribe handle`() = runTest {
        val source = CarUxRestrictionsSource { null }

        source.observe().test {
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `forwards restriction snapshots and unsubscribes on cancellation`() = runTest {
        var unsubscribed = false
        val expected = UxRestrictionsSnapshot(
            requiresDistractionOptimization = true,
            noKeyboard = true,
            maxCumulativeContentItems = 6
        )
        val source = CarUxRestrictionsSource { onChange ->
            onChange(expected)
            val unsubscribe = { unsubscribed = true }
            unsubscribe
        }

        source.observe().test {
            assertEquals(expected, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue("listener must be unregistered when collector cancels", unsubscribed)
    }

    @Test
    fun `swallows RuntimeException thrown during unsubscribe`() = runTest {
        var attempted = false
        val source = CarUxRestrictionsSource { onChange ->
            onChange(UxRestrictionsSnapshot(requiresDistractionOptimization = false))
            val unsubscribe = {
                attempted = true
                throw IllegalStateException("car service disconnected")
            }
            unsubscribe
        }

        source.observe().test {
            assertEquals(UxRestrictionsSnapshot(requiresDistractionOptimization = false), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(attempted)
    }
}
