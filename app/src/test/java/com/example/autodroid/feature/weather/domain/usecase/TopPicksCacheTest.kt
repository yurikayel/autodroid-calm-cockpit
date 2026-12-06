package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.RankedActivity
import com.example.autodroid.feature.weather.domain.model.ReasonKey
import com.example.autodroid.feature.weather.domain.model.RecommendedActivity
import com.example.autodroid.feature.weather.domain.model.TopPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TopPicksCacheTest {

    private fun pick(id: Long) = TopPick(
        Location(id, "C$id", 0.0, 0.0, "X", null),
        RankedActivity(RecommendedActivity.SKIING, 50, ReasonKey.SKI_IDEAL),
        0, 10.0
    )

    private val ttl = 45L * 60L * 1000L

    @Test
    fun `entries are keyed by count`() {
        val cache = TopPicksCache()
        cache.put(3, listOf(pick(1)), nowMillis = 0)
        assertEquals(listOf(pick(1)), cache.getIfFresh(3, 1))
        assertNull(cache.getIfFresh(5, 1))
    }

    @Test
    fun `expires after ttl`() {
        val cache = TopPicksCache()
        cache.put(3, listOf(pick(1)), nowMillis = 0)
        assertEquals(listOf(pick(1)), cache.getIfFresh(3, ttl))
        assertNull(cache.getIfFresh(3, ttl + 1))
    }

    @Test
    fun `partial result does not overwrite a fresh complete entry but replaces a stale one`() {
        val cache = TopPicksCache()
        cache.put(3, listOf(pick(1), pick(2), pick(3)), nowMillis = 0)
        cache.put(3, listOf(pick(9)), nowMillis = 1_000)
        assertEquals(3, cache.getIfFresh(3, 1_000)!!.size)
        cache.put(3, listOf(pick(9)), nowMillis = ttl + 1)
        assertEquals(listOf(pick(9)), cache.getIfFresh(3, ttl + 1))
    }

    @Test
    fun `empty lists are not cached and clear drops everything`() {
        val cache = TopPicksCache()
        cache.put(3, emptyList(), nowMillis = 0)
        assertNull(cache.getIfFresh(3, 0))
        cache.put(3, listOf(pick(1)), nowMillis = 0)
        cache.clear()
        assertNull(cache.getIfFresh(3, 0))
    }
}
