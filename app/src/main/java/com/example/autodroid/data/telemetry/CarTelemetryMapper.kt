package com.example.autodroid.data.telemetry

import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import kotlin.math.abs

/** Maps raw VHAL readings to [VehicleState]. Anything missing or implausible becomes `null` ("no data"). */
object CarTelemetryMapper {

    data class Raw(
        val speedMps: Any? = null,
        val rpm: Any? = null,
        val fuelMl: Any? = null,
        val fuelCapacityMl: Any? = null,
        val evBatteryWh: Any? = null,
        val evBatteryCapacityWh: Any? = null,
        val gear: Any? = null
    )

    fun map(raw: Raw): VehicleState = VehicleState(
        // Speed is negative in reverse on some cars; the dashboard shows magnitude.
        speedKmh = raw.speedMps.asFiniteFloat()?.let { abs(it) * MPS_TO_KMH },
        rpm = raw.rpm.asFiniteFloat()?.takeIf { it >= 0f },
        fuelLevelPercent = percent(raw.fuelMl, raw.fuelCapacityMl)
            ?: percent(raw.evBatteryWh, raw.evBatteryCapacityWh),
        gear = gear(raw.gear)
    )

    private fun percent(level: Any?, capacity: Any?): Float? {
        val l = level.asFiniteFloat() ?: return null
        val c = capacity.asFiniteFloat()?.takeIf { it > 0f } ?: return null
        return (l / c * 100f).coerceIn(0f, 100f)
    }

    /** android.car.VehicleGear flags, inlined so this mapper has no android.car dependency. */
    internal fun gear(value: Any?): Gear? {
        val flag = (value as? Number)?.toInt() ?: return null
        return when (flag) {
            GEAR_NEUTRAL -> Gear.Neutral
            GEAR_REVERSE -> Gear.Reverse
            GEAR_PARK -> Gear.Park
            GEAR_DRIVE -> Gear.Drive()
            else -> FORWARD_GEARS.indexOf(flag).takeIf { it >= 0 }?.let { Gear.Drive(it + 1) }
        }
    }

    private fun Any?.asFiniteFloat(): Float? =
        (this as? Number)?.toFloat()?.takeIf { it.isFinite() }

    private const val MPS_TO_KMH = 3.6f
    private const val GEAR_NEUTRAL = 0x0001
    private const val GEAR_REVERSE = 0x0002
    private const val GEAR_PARK = 0x0004
    private const val GEAR_DRIVE = 0x0008
    /** GEAR_FIRST (0x10) .. GEAR_NINTH (0x1000). */
    private val FORWARD_GEARS = (0 until 9).map { 0x0010 shl it }
}
