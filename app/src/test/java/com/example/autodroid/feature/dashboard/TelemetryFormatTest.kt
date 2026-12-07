package com.example.autodroid.feature.dashboard

import com.example.autodroid.domain.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Test

class TelemetryFormatTest {

    @Test
    fun `missing readings render as a dash, never zero`() {
        assertEquals("—", TelemetryFormat.speed(null))
        assertEquals("—", TelemetryFormat.fuelPercent(null))
        assertEquals("—", TelemetryFormat.range(null))
        assertEquals("—", TelemetryFormat.gear(null))
        assertEquals("Speed not available", TelemetryFormat.speedDescription(null))
    }

    @Test
    fun `real zero is still shown as zero`() {
        assertEquals("0", TelemetryFormat.speed(0f))
        assertEquals("0%", TelemetryFormat.fuelPercent(0f))
    }

    @Test
    fun `values are formatted`() {
        assertEquals("72", TelemetryFormat.speed(72.9f))
        assertEquals("62%", TelemetryFormat.fuelPercent(62.4f))
        assertEquals("~248 km", TelemetryFormat.range(62f))
        assertEquals("P", TelemetryFormat.gear(Gear.Park))
        assertEquals("N", TelemetryFormat.gear(Gear.Neutral))
        assertEquals("R", TelemetryFormat.gear(Gear.Reverse))
        assertEquals("D", TelemetryFormat.gear(Gear.Drive()))
        assertEquals("D3", TelemetryFormat.gear(Gear.Drive(3)))
        assertEquals("350 m", TelemetryFormat.distance(350.0))
        assertEquals("1.2 km", TelemetryFormat.distance(1_234.0))
    }
}
