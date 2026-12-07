package com.example.autodroid.data.telemetry

import kotlinx.coroutines.flow.Flow

/**
 * The vehicle properties the dashboard reads. Units are the VHAL ones (see [CarTelemetryMapper]).
 *
 * ENGINE_RPM is deliberately absent: it needs CAR_ENGINE_DETAILED, which is signature|privileged
 * (AOSP packages/services/Car/service/AndroidManifest.xml), so a normal app never gets it and
 * the dashboard shows rpm as "no data".
 */
enum class VehicleSignal {
    /** PERF_VEHICLE_SPEED, m/s. */
    SPEED,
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
