package com.example.autodroid.data.repository

import com.example.autodroid.data.repository.FakeTelemetryRepository.Companion.nextFuel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeTelemetryRepositoryTest {

    @Test
    fun `fuel only goes down while driving`() = runTest {
        val repository = FakeTelemetryRepository(backgroundScope)
        val fuel = mutableListOf<Float>()
        val job = launch { repository.vehicleState.collect { fuel += it.fuelLevelPercent!! } }

        advanceTimeBy(FakeTelemetryRepository.TICKS_PER_CYCLE * FakeTelemetryRepository.TICK_MS * 3)
        job.cancel()

        assertTrue("fuel was consumed", fuel.last() < FakeTelemetryRepository.INITIAL_FUEL)
        fuel.zipWithNext().forEach { (a, b) -> assertTrue("fuel jumped from $a to $b", b <= a) }
    }

    @Test
    fun `fuel does not reset when the dashboard resubscribes`() = runTest {
        val repository = FakeTelemetryRepository(backgroundScope)

        val first = launch { repository.vehicleState.collect {} }
        advanceTimeBy(FakeTelemetryRepository.TICKS_PER_CYCLE * FakeTelemetryRepository.TICK_MS * 2)
        val before = repository.vehicleState.value.fuelLevelPercent!!
        first.cancel()

        // Long enough for WhileSubscribed(5s) to stop the upstream, which used to restart fuel at 85.
        advanceTimeBy(60_000)
        val values = mutableListOf<Float>()
        val second = launch { repository.vehicleState.collect { values += it.fuelLevelPercent!! } }
        advanceTimeBy(2_000)
        runCurrent()
        second.cancel()

        assertTrue(before < FakeTelemetryRepository.INITIAL_FUEL)
        values.forEach { assertTrue("fuel went from $before back up to $it", it <= before) }
    }

    @Test
    fun `every reading is present in the simulation`() = runTest {
        val state = FakeTelemetryRepository(backgroundScope).vehicleState.first()

        assertNotNull(state.speedKmh)
        assertNotNull(state.rpm)
        assertNotNull(state.fuelLevelPercent)
        assertNotNull(state.gear)
    }

    @Test
    fun `nextFuel burns while moving and holds while parked`() {
        assertEquals(49.99f, nextFuel(50f, speedKmh = 40f), 0.0001f)
        assertEquals(50f, nextFuel(50f, speedKmh = 0f))
        assertEquals(0f, nextFuel(0f, speedKmh = 40f))
    }

    @Test
    fun `low tank is refilled only while parked`() {
        assertEquals(FakeTelemetryRepository.FULL, nextFuel(9.5f, speedKmh = 0f))
        assertTrue(nextFuel(9.5f, speedKmh = 40f) < 9.5f)
        assertEquals(10f, nextFuel(10f, speedKmh = 0f))
    }
}
