package com.example.autodroid.core.media

import app.cash.turbine.test
import com.example.autodroid.domain.model.RadioStation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingStoreTest {

    private val testStations = List(3) { RadioStation("$it", "Station $it", "f$it", "Pop", "https://example.com/$it") }
    private val store = NowPlayingStore().apply { setStations(testStations) }

    @Test
    fun `first station is selected once the list is set`() {
        assertEquals(testStations.first(), store.station.value)
    }

    @Test
    fun `empty store has placeholder and next is a no-op`() {
        val empty = NowPlayingStore()
        empty.next()
        empty.previous()

        assertEquals(NowPlayingStore.NO_STATION, empty.station.value)
    }

    @Test
    fun `next and previous wrap around`() {
        store.previous()
        assertEquals("2", store.station.value.id)
        store.next()
        assertEquals("0", store.station.value.id)
        store.next()
        assertEquals("1", store.station.value.id)
    }

    @Test
    fun `selectById reports unknown ids and leaves selection untouched`() {
        assertTrue(store.selectById("2"))
        assertFalse(store.selectById("nope"))
        assertEquals("2", store.station.value.id)
    }

    @Test
    fun `next emits a play request but plain select does not`() = runTest {
        store.playRequests.test {
            store.select(testStations[2])
            expectNoEvents()
            store.next()
            assertEquals("0", awaitItem().id)
        }
    }

    @Test
    fun `replacing the list keeps a station that still exists`() {
        store.selectById("1")
        store.setStations(testStations.drop(1))

        assertEquals("1", store.station.value.id)
    }
}
