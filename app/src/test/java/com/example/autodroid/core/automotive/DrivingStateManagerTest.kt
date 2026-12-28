package com.example.autodroid.core.automotive

import app.cash.turbine.test
import com.example.autodroid.data.telemetry.CarUxRestrictionsSource
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.repository.TelemetryRepository
import com.example.autodroid.testing.TestTelemetryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingStateManagerTest {

    @Test
    fun `head unit treats unknown speed as driving, before and after the first reading`() =
        runTest(UnconfinedTestDispatcher()) {
            val telemetry = TestTelemetryRepository(VehicleState.NO_DATA)
            val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_DRIVING)

            assertTrue("restricted before any event", manager.isDriving.value)
            backgroundScope.launch { manager.isDriving.collect {} }
            assertTrue("no permission / unsupported speed stays restricted", manager.isDriving.value)

            telemetry.emit(VehicleState(speedKmh = 0f))
            assertFalse("known parked speed lifts the restriction", manager.isDriving.value)

            telemetry.emit(VehicleState(speedKmh = 40f))
            assertTrue(manager.isDriving.value)

            telemetry.emit(VehicleState.NO_DATA) // signal lost
            assertTrue("losing speed fails closed", manager.isDriving.value)
        }

    @Test
    fun `phone demo treats unknown speed as parked`() = runTest(UnconfinedTestDispatcher()) {
        val telemetry = TestTelemetryRepository(VehicleState.NO_DATA)
        val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_PARKED)
        backgroundScope.launch { manager.isDriving.collect {} }

        assertFalse(manager.isDriving.value)
        telemetry.emit(VehicleState(speedKmh = 40f))
        assertTrue(manager.isDriving.value)
    }

    @Test
    fun `policy fails open only for the fake source on a non automotive device`() {
        assertEquals(UnknownSpeedPolicy.TREAT_AS_PARKED, UnknownSpeedPolicy.select(isAutomotiveDevice = false, usesCarTelemetry = false))
        assertEquals(UnknownSpeedPolicy.TREAT_AS_DRIVING, UnknownSpeedPolicy.select(isAutomotiveDevice = true, usesCarTelemetry = false))
        assertEquals(UnknownSpeedPolicy.TREAT_AS_DRIVING, UnknownSpeedPolicy.select(isAutomotiveDevice = false, usesCarTelemetry = true))
        assertEquals(UnknownSpeedPolicy.TREAT_AS_DRIVING, UnknownSpeedPolicy.select(isAutomotiveDevice = true, usesCarTelemetry = true))
    }

    @Test
    fun `telemetry and ux restrictions stop when nobody observes driving state`() = runTest(UnconfinedTestDispatcher()) {
        var telemetryActive = 0
        var uxrActive = 0
        val source = MutableStateFlow(VehicleState(speedKmh = 0f))
        val telemetry = object : TelemetryRepository {
            override val vehicleState: StateFlow<VehicleState> = source
                .onStart { telemetryActive++ }
                .onCompletion { telemetryActive-- }
                .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), VehicleState.NO_DATA)
        }
        val uxr = object : UxRestrictionsSource {
            override fun observe(): Flow<UxRestrictionsSnapshot?> = MutableStateFlow<UxRestrictionsSnapshot?>(null)
                .onStart { uxrActive++ }
                .onCompletion { uxrActive-- }
        }
        val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_DRIVING, uxr)
        assertEquals("nothing runs before a subscriber", 0, telemetryActive)
        assertEquals("ux listener does not register before a subscriber", 0, uxrActive)

        val screen = launch { manager.isDriving.collect {} }
        assertEquals(1, telemetryActive)
        assertEquals(1, uxrActive)

        screen.cancel()
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals("app in background: ticker / car callbacks stopped", 0, telemetryActive)
        assertEquals("app in background: ux restrictions listener stopped", 0, uxrActive)
    }

    @Test
    fun `requiresDistractionOptimization forces driving mode even at zero speed`() =
        runTest(UnconfinedTestDispatcher()) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(
                UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            )
            val uxr = object : UxRestrictionsSource {
                override fun observe(): Flow<UxRestrictionsSnapshot?> = restrictions
            }
            val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_DRIVING, uxr)
            assertTrue("initial state fails closed before a subscriber", manager.isDriving.value)

            manager.isDriving.test {
                assertFalse("parked and unrestricted", awaitItem())

                restrictions.value = UxRestrictionsSnapshot(
                    requiresDistractionOptimization = true,
                    noKeyboard = true,
                    maxCumulativeContentItems = 6
                )
                assertTrue("platform restriction forces driving at 0 km/h", awaitItem())

                restrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = false)
                assertFalse("lifting platform restriction at 0 km/h returns to parked", awaitItem())
            }
        }

    @Test
    fun `LinkageError in ux restrictions source falls back to speed policy`() =
        runTest(UnconfinedTestDispatcher()) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val uxr = CarUxRestrictionsSource { throw NoClassDefFoundError("android.car.drivingstate.CarUxRestrictionsManager") }
            val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_DRIVING, uxr)
            assertTrue("initial state fails closed before a subscriber", manager.isDriving.value)

            manager.isDriving.test {
                assertFalse("known 0 km/h stays parked when android.car is missing", awaitItem())

                telemetry.emit(VehicleState(speedKmh = 40f))
                assertTrue("speed fallback engages driving mode", awaitItem())

                telemetry.emit(VehicleState.NO_DATA)
                expectNoEvents()
                assertTrue("stays driving when speed is lost", manager.isDriving.value)
            }
        }

    @Test
    fun `unrestricted platform snapshot does not weaken speed threshold or unknown policy`() =
        runTest(UnconfinedTestDispatcher()) {
            val telemetry = TestTelemetryRepository(VehicleState.NO_DATA)
            val uxr = object : UxRestrictionsSource {
                override fun observe(): Flow<UxRestrictionsSnapshot?> =
                    MutableStateFlow(UxRestrictionsSnapshot(requiresDistractionOptimization = false))
            }
            val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_DRIVING, uxr)
            backgroundScope.launch { manager.isDriving.collect {} }

            assertTrue("unknown speed on head unit stays restricted", manager.isDriving.value)
            telemetry.emit(VehicleState(speedKmh = 40f))
            assertTrue("speed above threshold stays restricted", manager.isDriving.value)
            telemetry.emit(VehicleState(speedKmh = 0f))
            assertFalse("known 0 km/h lifts restriction", manager.isDriving.value)
        }

    @Test
    fun `uxRestrictions propagates noKeyboard and maxCumulativeContentItems and resets on null`() =
        runTest(UnconfinedTestDispatcher()) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(null)
            val uxr = object : UxRestrictionsSource {
                override fun observe(): Flow<UxRestrictionsSnapshot?> = restrictions
            }
            val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_PARKED, uxr)

            manager.uxRestrictions.test {
                val initial = awaitItem()
                assertFalse(initial.noKeyboard)
                assertEquals(UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS, initial.maxCumulativeContentItems)

                restrictions.value = UxRestrictionsSnapshot(
                    requiresDistractionOptimization = true,
                    noKeyboard = true,
                    maxCumulativeContentItems = 3
                )
                val restricted = awaitItem()
                assertTrue(restricted.requiresDistractionOptimization)
                assertTrue(restricted.noKeyboard)
                assertEquals(3, restricted.maxCumulativeContentItems)

                restrictions.value = null
                val reset = awaitItem()
                assertFalse(reset.noKeyboard)
                assertEquals(UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS, reset.maxCumulativeContentItems)
            }
        }

    @Test
    fun `collecting both isDriving and uxRestrictions shares one upstream listener`() =
        runTest(UnconfinedTestDispatcher()) {
            var uxrActive = 0
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val uxr = object : UxRestrictionsSource {
                override fun observe(): Flow<UxRestrictionsSnapshot?> = MutableStateFlow<UxRestrictionsSnapshot?>(null)
                    .onStart { uxrActive++ }
                    .onCompletion { uxrActive-- }
            }
            val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_PARKED, uxr)

            val drivingJob = launch { manager.isDriving.collect {} }
            val restrictionsJob = launch { manager.uxRestrictions.collect {} }
            assertEquals(1, uxrActive)

            drivingJob.cancel()
            restrictionsJob.cancel()
            advanceTimeBy(5_001)
            runCurrent()
            assertEquals(0, uxrActive)
        }
}
