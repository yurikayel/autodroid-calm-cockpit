package com.example.autodroid.feature.dashboard

import com.example.autodroid.domain.model.Gear

/** Text for dashboard readings. A missing reading is always [NO_DATA], never "0". */
object TelemetryFormat {
    const val NO_DATA = "—"

    /** Rough demo range: ~400 km on a full tank. */
    private const val KM_PER_PERCENT = 4

    fun speed(kmh: Float?): String = kmh?.toInt()?.toString() ?: NO_DATA

    fun speedDescription(kmh: Float?): String =
        if (kmh == null) "Speed not available" else "Speed ${kmh.toInt()} kilometers per hour"

    fun fuelPercent(percent: Float?): String = percent?.let { "${it.toInt()}%" } ?: NO_DATA

    fun range(percent: Float?): String = percent?.let { "~${(it * KM_PER_PERCENT).toInt()} km" } ?: NO_DATA

    fun gear(gear: Gear?): String = when (gear) {
        null -> NO_DATA
        Gear.Park -> "P"
        Gear.Neutral -> "N"
        Gear.Reverse -> "R"
        is Gear.Drive -> gear.number?.let { "D$it" } ?: "D"
    }

    fun distance(meters: Double): String =
        if (meters >= 1_000) "%.1f km".format(java.util.Locale.ROOT, meters / 1_000) else "${meters.toInt()} m"
}
