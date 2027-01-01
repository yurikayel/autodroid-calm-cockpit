package com.example.autodroid.domain.usecase

import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.repository.TelemetryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GetTelemetryUseCaseTest {

    private class FakeTelemetryRepository(
        override val vehicleState: MutableStateFlow<VehicleState>
    ) : TelemetryRepository

    @Test
    fun `returns the repository vehicleState flow instance`() {
        val stateFlow = MutableStateFlow(VehicleState.NO_DATA)
        val useCase = GetTelemetryUseCase(FakeTelemetryRepository(stateFlow))

        assertSame(stateFlow, useCase())
    }

    @Test
    fun `reflects latest vehicle state updates including NO_DATA`() {
        val stateFlow = MutableStateFlow(VehicleState.NO_DATA)
        val useCase = GetTelemetryUseCase(FakeTelemetryRepository(stateFlow))
        val observed = useCase()

        assertEquals(VehicleState.NO_DATA, observed.value)

        val driving = VehicleState(speedKmh = 64f, rpm = 2200f, fuelLevelPercent = 78f, gear = Gear.Drive(4))
        stateFlow.value = driving
        assertEquals(driving, observed.value)

        stateFlow.value = VehicleState.NO_DATA
        assertEquals(VehicleState.NO_DATA, observed.value)
    }

    @Test
    fun `emits ordered telemetry transitions across gears partial loss and recovery`() = runTest {
        val stateFlow = MutableStateFlow(VehicleState.NO_DATA)
        val useCase = GetTelemetryUseCase(FakeTelemetryRepository(stateFlow))
        val emissions = mutableListOf<VehicleState>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            useCase().collect { emissions.add(it) }
        }

        val sequence = listOf(
            VehicleState(speedKmh = 0f, rpm = 800f, fuelLevelPercent = 90f, gear = Gear.Park),
            VehicleState(speedKmh = 8f, rpm = 1200f, fuelLevelPercent = 90f, gear = Gear.Reverse),
            VehicleState(speedKmh = 0f, rpm = 750f, fuelLevelPercent = 90f, gear = Gear.Neutral),
            VehicleState(speedKmh = 15f, rpm = 1600f, fuelLevelPercent = 89f, gear = Gear.Drive(null)),
            VehicleState(speedKmh = 80f, rpm = 2400f, fuelLevelPercent = 88f, gear = Gear.Drive(5)),
            VehicleState(speedKmh = null, rpm = 2400f, fuelLevelPercent = 88f, gear = Gear.Drive(5)),
            VehicleState.NO_DATA,
            VehicleState(speedKmh = 42f, rpm = 1800f, fuelLevelPercent = 87f, gear = Gear.Drive(3))
        )
        sequence.forEach { stateFlow.value = it }
        job.cancel()

        assertEquals(listOf(VehicleState.NO_DATA) + sequence, emissions)
    }

    @Test
    fun `preserves null sensor fields without coercing them to zero`() {
        val unknown = VehicleState.NO_DATA
        val parkedZero = VehicleState(speedKmh = 0f, rpm = 0f, fuelLevelPercent = 0f, gear = Gear.Park)
        val stateFlow = MutableStateFlow(unknown)
        val useCase = GetTelemetryUseCase(FakeTelemetryRepository(stateFlow))

        assertNull(useCase().value.speedKmh)
        assertNull(useCase().value.rpm)
        assertNull(useCase().value.fuelLevelPercent)
        assertNull(useCase().value.gear)

        stateFlow.value = parkedZero
        assertEquals(0f, useCase().value.speedKmh)
        assertEquals(0f, useCase().value.rpm)
        assertEquals(0f, useCase().value.fuelLevelPercent)
        assertEquals(Gear.Park, useCase().value.gear)
    }

    @Test
    fun `remains usable for new collectors after another collector fails`() = runTest {
        val stateFlow = MutableStateFlow(VehicleState.NO_DATA)
        val useCase = GetTelemetryUseCase(FakeTelemetryRepository(stateFlow))

        var caught: IllegalStateException? = null
        try {
            useCase().collect { throw IllegalStateException("collector boom") }
        } catch (e: IllegalStateException) {
            caught = e
        }
        assertEquals("collector boom", caught?.message)

        val emissions = mutableListOf<VehicleState>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            useCase().collect { emissions.add(it) }
        }
        val recovered = VehicleState(speedKmh = 30f, gear = Gear.Drive(2))
        stateFlow.value = recovered
        job.cancel()

        assertEquals(listOf(VehicleState.NO_DATA, recovered), emissions)
    }
}
