package com.example.autodroid.data.telemetry

import com.example.autodroid.data.telemetry.CarTelemetryMapper.Raw
import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarTelemetryMapperTest {

    @Test
    fun `nothing reported maps to no data`() {
        assertEquals(VehicleState.NO_DATA, CarTelemetryMapper.map(Raw()))
    }

    @Test
    fun `speed is converted from metres per second and shown as magnitude`() {
        assertEquals(36f, CarTelemetryMapper.map(Raw(speedMps = 10f)).speedKmh!!, 0.001f)
        assertEquals(18f, CarTelemetryMapper.map(Raw(speedMps = -5f)).speedKmh!!, 0.001f)
        assertNull(CarTelemetryMapper.map(Raw(speedMps = Float.NaN)).speedKmh)
        assertNull(CarTelemetryMapper.map(Raw(speedMps = "fast")).speedKmh)
    }

    @Test
    fun `fuel percent needs both level and capacity`() {
        assertEquals(25f, CarTelemetryMapper.map(Raw(fuelMl = 12_500f, fuelCapacityMl = 50_000f)).fuelLevelPercent!!, 0.001f)
        assertNull(CarTelemetryMapper.map(Raw(fuelMl = 12_500f)).fuelLevelPercent)
        assertNull(CarTelemetryMapper.map(Raw(fuelMl = 12_500f, fuelCapacityMl = 0f)).fuelLevelPercent)
        assertEquals(100f, CarTelemetryMapper.map(Raw(fuelMl = 60_000f, fuelCapacityMl = 50_000f)).fuelLevelPercent!!, 0.001f)
    }

    @Test
    fun `ev battery is used when there is no fuel tank`() {
        val state = CarTelemetryMapper.map(Raw(evBatteryWh = 30_000f, evBatteryCapacityWh = 60_000f))
        assertEquals(50f, state.fuelLevelPercent!!, 0.001f)
    }

    @Test
    fun `negative rpm is treated as invalid`() {
        assertEquals(1500f, CarTelemetryMapper.map(Raw(rpm = 1500f)).rpm)
        assertNull(CarTelemetryMapper.map(Raw(rpm = -1f)).rpm)
    }

    @Test
    fun `vehicle gear flags map to gears`() {
        assertEquals(Gear.Neutral, CarTelemetryMapper.gear(0x1))
        assertEquals(Gear.Reverse, CarTelemetryMapper.gear(0x2))
        assertEquals(Gear.Park, CarTelemetryMapper.gear(0x4))
        assertEquals(Gear.Drive(), CarTelemetryMapper.gear(0x8))
        assertEquals(Gear.Drive(1), CarTelemetryMapper.gear(0x10))
        assertEquals(Gear.Drive(3), CarTelemetryMapper.gear(0x40))
        assertEquals(Gear.Drive(9), CarTelemetryMapper.gear(0x1000))
        assertNull(CarTelemetryMapper.gear(0)) // GEAR_UNKNOWN
        assertNull(CarTelemetryMapper.gear(null))
    }
}
