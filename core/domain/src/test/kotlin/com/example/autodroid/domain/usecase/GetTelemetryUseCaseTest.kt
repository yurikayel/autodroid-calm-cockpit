package com.example.autodroid.domain.usecase

import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.repository.TelemetryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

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
}
