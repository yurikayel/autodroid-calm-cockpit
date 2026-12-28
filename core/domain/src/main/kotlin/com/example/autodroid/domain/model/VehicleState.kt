package com.example.autodroid.domain.model

/**
 * Latest vehicle telemetry. Every reading is nullable: `null` means "no data" (property unsupported,
 * permission missing, sensor unavailable or not reported yet) and must never be shown as 0.
 */
data class VehicleState(
    val speedKmh: Float? = null,
    val rpm: Float? = null,
    /** Fuel, or battery charge on an EV, as 0..100. */
    val fuelLevelPercent: Float? = null,
    val gear: Gear? = null
) {
    companion object {
        /** Nothing is known yet. */
        val NO_DATA = VehicleState()
    }
}

/** Selected gear. [Drive.number] is the concrete forward gear when the car reports one. */
sealed interface Gear {
    data object Park : Gear
    data object Neutral : Gear
    data object Reverse : Gear
    data class Drive(val number: Int? = null) : Gear
}
