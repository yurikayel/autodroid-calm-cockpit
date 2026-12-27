package com.example.autodroid.data.repository

import com.example.autodroid.data.telemetry.CarTelemetryMapper
import com.example.autodroid.data.telemetry.VehiclePropertySource
import com.example.autodroid.data.telemetry.VehicleSignal
import com.example.autodroid.di.ApplicationScope
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.repository.TelemetryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real head-unit telemetry from CarPropertyManager (through [VehiclePropertySource]).
 * Signals the car does not support, or that the app may not read, stay `null` ("no data").
 */
@Singleton
class CarTelemetryRepository @Inject constructor(
    source: VehiclePropertySource,
    @ApplicationScope scope: CoroutineScope
) : TelemetryRepository {

    private fun VehiclePropertySource.signal(s: VehicleSignal): Flow<Any?> =
        observe(s).onStart { emit(null) }

    override val vehicleState: StateFlow<VehicleState> = combine(
        combine(
            source.signal(VehicleSignal.SPEED),
            source.signal(VehicleSignal.GEAR)
        ) { speed, gear -> speed to gear },
        combine(
            source.signal(VehicleSignal.FUEL_LEVEL),
            source.signal(VehicleSignal.FUEL_CAPACITY),
            source.signal(VehicleSignal.EV_BATTERY_LEVEL),
            source.signal(VehicleSignal.EV_BATTERY_CAPACITY)
        ) { fuel, fuelCap, ev, evCap -> listOf(fuel, fuelCap, ev, evCap) }
    ) { (speed, gear), (fuel, fuelCap, ev, evCap) ->
        CarTelemetryMapper.map(
            CarTelemetryMapper.Raw(
                speedMps = speed,
                rpm = null, // CAR_ENGINE_DETAILED is not grantable to normal apps; see VehicleSignal.
                fuelMl = fuel,
                fuelCapacityMl = fuelCap,
                evBatteryWh = ev,
                evBatteryCapacityWh = evCap,
                gear = gear
            )
        )
    }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), VehicleState.NO_DATA)
}
