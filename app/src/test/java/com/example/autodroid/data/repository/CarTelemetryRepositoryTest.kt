package com.example.autodroid.data.repository

import com.example.autodroid.data.telemetry.VehiclePropertySource
import com.example.autodroid.data.telemetry.VehicleSignal
import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarTelemetryRepositoryTest {

    private class FakeSource : VehiclePropertySource {
        val signals = VehicleSignal.entries.associateWith { MutableSharedFlow<Any?>(replay = 1) }
        override fun observe(signal: VehicleSignal): Flow<Any?> = signals.getValue(signal)
    }

    @Test
    fun `combines car properties into vehicle state`() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeSource()
        val repository = CarTelemetryRepository(source, backgroundScope)
        val job = launch { repository.vehicleState.collect {} }

        source.signals.getValue(VehicleSignal.SPEED).emit(20f)
        source.signals.getValue(VehicleSignal.GEAR).emit(0x8)
        source.signals.getValue(VehicleSignal.FUEL_LEVEL).emit(20_000f)
        source.signals.getValue(VehicleSignal.FUEL_CAPACITY).emit(40_000f)

        val state = repository.vehicleState.value
        assertEquals(72f, state.speedKmh!!, 0.01f)
        assertEquals(Gear.Drive(), state.gear)
        assertEquals(50f, state.fuelLevelPercent!!, 0.01f)
        assertNull("rpm never reported", state.rpm)
        job.cancel()
    }

    @Test
    fun `unsupported or forbidden properties are no data, not zero`() = runTest(UnconfinedTestDispatcher()) {
        // What CarPropertyManagerSource emits when a property is unsupported or permission is missing.
        val source = object : VehiclePropertySource {
            override fun observe(signal: VehicleSignal): Flow<Any?> = flowOf(null)
        }
        val repository = CarTelemetryRepository(source, backgroundScope)
        val job = launch { repository.vehicleState.collect {} }

        assertEquals(VehicleState.NO_DATA, repository.vehicleState.value)
        job.cancel()
    }

    @Test
    fun `a signal that becomes unavailable goes back to no data`() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeSource()
        val repository = CarTelemetryRepository(source, backgroundScope)
        val job = launch { repository.vehicleState.collect {} }

        source.signals.getValue(VehicleSignal.SPEED).emit(10f)
        assertEquals(36f, repository.vehicleState.value.speedKmh!!, 0.01f)

        source.signals.getValue(VehicleSignal.SPEED).emit(null)
        assertNull(repository.vehicleState.value.speedKmh)
        job.cancel()
    }

    @Test
    fun `state is published before every signal has reported`() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeSource()
        val repository = CarTelemetryRepository(source, backgroundScope)
        val job = launch { repository.vehicleState.collect {} }

        source.signals.getValue(VehicleSignal.SPEED).emit(5f)

        assertEquals(18f, repository.vehicleState.value.speedKmh!!, 0.01f)
        job.cancel()
    }
}
