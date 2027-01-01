package com.example.autodroid.domain.usecase

import com.example.autodroid.domain.model.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitBrowsingWhileDrivingUseCaseTest {

    private val limit = LimitBrowsingWhileDrivingUseCase()
    private val max = LimitBrowsingWhileDrivingUseCase.MAX_ITEMS_WHILE_DRIVING

    private fun stations(count: Int) = List(count) { RadioStation("$it", "Station $it", "9$it.0 MHz", "Pop", "https://example.com/$it") }

    @Test
    fun `parked keeps the full list`() {
        val result = limit(stations(max + 3), isDriving = false)

        assertEquals(max + 3, result.stations.size)
        assertFalse(result.isRestricted)
    }

    @Test
    fun `driving caps a long list and reports what was hidden`() {
        val result = limit(stations(max + 3), isDriving = true)

        assertEquals(max, result.stations.size)
        assertEquals(3, result.hiddenCount)
        assertTrue(result.isRestricted)
    }

    @Test
    fun `driving with a short list is not restricted`() {
        val result = limit(stations(max), isDriving = true)

        assertEquals(max, result.stations.size)
        assertFalse(result.isRestricted)
    }

    @Test
    fun `platform maxCumulativeContentItems overrides default cap while driving`() {
        val tighter = limit(stations(8), isDriving = true, maxCumulativeContentItems = 2)
        assertEquals(2, tighter.stations.size)
        assertEquals(6, tighter.hiddenCount)
        assertTrue(tighter.isRestricted)

        val wider = limit(stations(8), isDriving = true, maxCumulativeContentItems = 6)
        assertEquals(6, wider.stations.size)
        assertEquals(2, wider.hiddenCount)

        val zero = limit(stations(3), isDriving = true, maxCumulativeContentItems = 0)
        assertEquals(0, zero.stations.size)
        assertEquals(3, zero.hiddenCount)
    }

    @Test
    fun `unlimited platform value falls back to default cap while driving`() {
        val result = limit(stations(max + 2), isDriving = true, maxCumulativeContentItems = -1)

        assertEquals(max, result.stations.size)
        assertEquals(2, result.hiddenCount)
    }

    @Test
    fun `parked ignores maxCumulativeContentItems`() {
        val result = limit(stations(8), isDriving = false, maxCumulativeContentItems = 2)

        assertEquals(8, result.stations.size)
        assertFalse(result.isRestricted)
    }

    @Test
    fun `empty list is never restricted across parked driving zero negative and max caps`() {
        val caps = listOf(0, -1, -5, Int.MIN_VALUE, max, Int.MAX_VALUE)

        for (isDriving in listOf(false, true)) {
            for (cap in caps) {
                val result = limit(emptyList(), isDriving = isDriving, maxCumulativeContentItems = cap)
                assertTrue("driving=$isDriving cap=$cap", result.stations.isEmpty())
                assertEquals("driving=$isDriving cap=$cap", 0, result.hiddenCount)
                assertFalse("driving=$isDriving cap=$cap", result.isRestricted)
            }
        }
    }

    @Test
    fun `negative maxCumulativeContentItems values fall back to default cap while driving`() {
        val negativeCaps = listOf(-1, -2, -100, Int.MIN_VALUE)
        val input = stations(max + 3)

        for (cap in negativeCaps) {
            val result = limit(input, isDriving = true, maxCumulativeContentItems = cap)
            assertEquals("cap=$cap", max, result.stations.size)
            assertEquals("cap=$cap", 3, result.hiddenCount)
            assertTrue("cap=$cap", result.isRestricted)
            assertEquals("cap=$cap", input.take(max), result.stations)
        }
    }

    @Test
    fun `Int MAX_VALUE cap keeps full list without overflow while driving`() {
        val input = stations(max + 5)

        val result = limit(input, isDriving = true, maxCumulativeContentItems = Int.MAX_VALUE)

        assertEquals(input, result.stations)
        assertEquals(0, result.hiddenCount)
        assertFalse(result.isRestricted)
    }

    @Test
    fun `exact cap boundary stays unrestricted and plus one hides one preserving order`() {
        val caps = listOf(0, 1, max)

        for (cap in caps) {
            val exactInput = stations(cap)
            val exact = limit(exactInput, isDriving = true, maxCumulativeContentItems = cap)
            assertEquals("exact cap=$cap", exactInput, exact.stations)
            assertEquals("exact cap=$cap", 0, exact.hiddenCount)
            assertFalse("exact cap=$cap", exact.isRestricted)

            val overInput = stations(cap + 1)
            val over = limit(overInput, isDriving = true, maxCumulativeContentItems = cap)
            assertEquals("over cap=$cap", overInput.take(cap), over.stations)
            assertEquals("over cap=$cap", 1, over.hiddenCount)
            assertTrue("over cap=$cap", over.isRestricted)
        }
    }

    @Test
    fun `transitioning from driving to parked restores full unmodified station list`() {
        val original = stations(max + 4)

        val parkedBefore = limit(original, isDriving = false)
        val drivingCustom = limit(original, isDriving = true, maxCumulativeContentItems = 2)
        val drivingDefault = limit(original, isDriving = true)
        val parkedAfter = limit(original, isDriving = false, maxCumulativeContentItems = 2)

        assertEquals(original, parkedBefore.stations)
        assertEquals(2, drivingCustom.stations.size)
        assertEquals(max + 2, drivingCustom.hiddenCount)
        assertEquals(max, drivingDefault.stations.size)
        assertEquals(4, drivingDefault.hiddenCount)
        assertEquals(original, parkedAfter.stations)
        assertEquals(0, parkedAfter.hiddenCount)
        assertFalse(parkedAfter.isRestricted)
    }
}
