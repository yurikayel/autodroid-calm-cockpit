package com.example.autodroid.data.telemetry

import kotlinx.coroutines.flow.Flow

/** The vehicle properties the dashboard reads. Units are the VHAL ones (see [CarTelemetryMapper]). */
enum class VehicleSignal {
    /** PERF_VEHICLE_SPEED, m/s. */
    SPEED,
    /** ENGINE_RPM. */
    ENGINE_RPM,
    /** FUEL_LEVEL, millilitres. */
    FUEL_LEVEL,
    /** INFO_FUEL_CAPACITY, millilitres. */
    FUEL_CAPACITY,
    /** EV_BATTERY_LEVEL, Wh. */
    EV_BATTERY_LEVEL,
    /** INFO_EV_BATTERY_CAPACITY, Wh. */
    EV_BATTERY_CAPACITY,
    /** GEAR_SELECTION, a VehicleGear flag. */
    GEAR
}

/**
 * Thin seam over CarPropertyManager so the repository logic runs on the JVM.
 *
 * [observe] emits the raw value on every change and `null` whenever the signal has no usable value:
 * the property is unsupported, the permission is missing, the car service is unreachable, or the
 * value's status is not AVAILABLE. It must never throw for those cases.
 */
interface VehiclePropertySource {
    fun observe(signal: VehicleSignal): Flow<Any?>
}
