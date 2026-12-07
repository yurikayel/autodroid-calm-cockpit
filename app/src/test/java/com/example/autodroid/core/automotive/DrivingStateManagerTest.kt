package com.example.autodroid.core.automotive

import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.repository.TelemetryRepository
import com.example.autodroid.testing.TestTelemetryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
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
    fun `telemetry upstream stops when nobody observes driving state`() = runTest(UnconfinedTestDispatcher()) {
        var active = 0
        val source = MutableStateFlow(VehicleState(speedKmh = 0f))
        val telemetry = object : TelemetryRepository {
            override val vehicleState: StateFlow<VehicleState> = source
                .onStart { active++ }
                .onCompletion { active-- }
                .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), VehicleState.NO_DATA)
        }
        val manager = DrivingStateManager(telemetry, backgroundScope, UnknownSpeedPolicy.TREAT_AS_DRIVING)
        assertEquals("nothing runs before a subscriber", 0, active)

        val screen = launch { manager.isDriving.collect {} }
        assertEquals(1, active)

        screen.cancel()
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals("app in background: ticker / car callbacks stopped", 0, active)
    }
}
