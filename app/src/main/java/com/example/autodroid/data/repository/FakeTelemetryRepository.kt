package com.example.autodroid.data.repository

import com.example.autodroid.di.ApplicationScope
import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.repository.TelemetryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Simulates a drive cycle (park, accelerate, cruise, brake) so UX restrictions
 * visibly switch on and off during a demo on a standard emulator.
 *
 * Fuel lives in the repository, not in the flow, so it keeps going down across
 * WhileSubscribed restarts (leaving and re-entering the dashboard) instead of jumping back up.
 * It only goes up through [refuelIfLow], a refill while parked.
 */
@Singleton
class FakeTelemetryRepository @Inject constructor(
    @ApplicationScope scope: CoroutineScope
) : TelemetryRepository {

    @Volatile
    private var fuel = INITIAL_FUEL

    override val vehicleState: StateFlow<VehicleState> = flow {
        while (true) {
            for (tick in 0 until TICKS_PER_CYCLE) {
                val speed = speedAt(tick)
                fuel = nextFuel(fuel, speed)
                emit(stateFor(speed, fuel))
                delay(TICK_MS)
            }
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), stateFor(0f, fuel))

    private fun stateFor(speed: Float, fuel: Float) = VehicleState(
        speedKmh = speed,
        rpm = if (speed == 0f) IDLE_RPM else IDLE_RPM + (speed % 30f) * 60f,
        fuelLevelPercent = fuel,
        gear = if (speed == 0f) Gear.Park else Gear.Drive((speed / 30f).toInt() + 1)
    )

    private fun speedAt(tick: Int): Float = when {
        tick < PARK_TICKS -> 0f
        tick < PARK_TICKS + RAMP_TICKS -> (tick - PARK_TICKS) * STEP
        tick < PARK_TICKS + RAMP_TICKS + CRUISE_TICKS -> CRUISE_KMH
        else -> (CRUISE_KMH - (tick - PARK_TICKS - RAMP_TICKS - CRUISE_TICKS) * STEP).coerceAtLeast(0f)
    }

    internal companion object {
        const val TICK_MS = 100L
        const val PARK_TICKS = 80
        const val RAMP_TICKS = 50
        const val CRUISE_TICKS = 60
        const val TICKS_PER_CYCLE = PARK_TICKS + RAMP_TICKS * 2 + CRUISE_TICKS
        const val CRUISE_KMH = 80f
        const val STEP = CRUISE_KMH / RAMP_TICKS
        const val IDLE_RPM = 800f
        const val INITIAL_FUEL = 85f
        const val BURN_PER_MOVING_TICK = 0.01f
        const val REFILL_BELOW = 10f
        const val FULL = 100f

        /** Burns fuel while moving; refills to full when parked with a low tank. Never jumps otherwise. */
        fun nextFuel(current: Float, speedKmh: Float): Float = when {
            speedKmh > 0f -> (current - BURN_PER_MOVING_TICK).coerceAtLeast(0f)
            else -> refuelIfLow(current)
        }

        fun refuelIfLow(current: Float): Float = if (current < REFILL_BELOW) FULL else current
    }
}
