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
}
