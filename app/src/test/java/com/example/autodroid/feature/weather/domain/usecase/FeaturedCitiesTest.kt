package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.ScoringThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FeaturedCitiesTest {

    private val featured = FeaturedCities()

    @Test
    fun `returns distinct cities up to requested count`() {
        val picks = featured.randomWeightedByPopulation(5, Random(1))
        assertEquals(5, picks.size)
        assertEquals(5, picks.map { it.placeKey }.toSet().size)
        assertEquals(featured.all.size, featured.randomWeightedByPopulation(1000, Random(2)).size)
    }

    @Test
    fun `mountain share of single draws is near the configured 30 percent`() {
        val random = Random(7)
        val n = 3000
        val mountain = (1..n).count {
            val c = featured.randomWeightedByPopulation(1, random).single()
            (c.elevation ?: 0.0) >= ScoringThresholds.SKI_ELEVATION_MOUNTAIN_MIN
        }
        assertEquals(0.3, mountain.toDouble() / n, 0.05)
    }

    @Test
    fun `both mountain and non-mountain cities show up over a sample`() {
        val random = Random(42)
        val seen = mutableSetOf<String>()
        repeat(300) { featured.randomWeightedByPopulation(5, random).forEach { seen += it.name } }
        val mountain = featured.all.filter { (it.elevation ?: 0.0) >= ScoringThresholds.SKI_ELEVATION_MOUNTAIN_MIN }
        assertTrue(mountain.isNotEmpty())
        assertTrue("every mountain city appears", mountain.all { it.name in seen })
        assertTrue("every featured city appears", featured.all.all { it.name in seen })
    }
}
