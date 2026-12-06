package com.example.autodroid.feature.weather.domain.usecase.scorer

import com.example.autodroid.feature.weather.domain.model.ActivityContext
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityScorerTest {

    private fun location(sea: Boolean = false, elevation: Double? = null) = Location(
        id = 1, name = "X", latitude = 0.0, longitude = 0.0, country = "C", admin1 = null,
        elevation = elevation, hasSeaAccess = sea
    )

    private fun day(
        max: Double = 20.0,
        min: Double = 20.0,
        precip: Double = 0.0,
        snow: Double = 0.0,
        wind: Double = 10.0,
        wave: Double? = null
    ) = DailyForecast("2026-01-01", 0, max, min, precip, snow, wind, wave)

    private fun ctx(day: DailyForecast, loc: Location = location()) = ActivityContext(loc, day)

    // --- Surf ---

    @Test
    fun `surf applies only with sea access`() {
        assertTrue(SurfScorer().isApplicable(ctx(day(), location(sea = true))))
        assertFalse(SurfScorer().isApplicable(ctx(day(), location(sea = false))))
    }

    @Test
    fun `surf ideal waves light wind warm air gives 100`() {
        // 45 + 35 + 15 + 10 = 105 -> clamped
        assertEquals(100, SurfScorer().score(ctx(day(wave = 1.0, wind = 10.0, max = 25.0, min = 25.0))).score)
    }

    @Test
    fun `surf wave boundaries`() {
        val s = SurfScorer()
        // wind 25 (neutral), cold air: only the wave term moves the 45 base
        fun score(w: Double) = s.score(ctx(day(wave = w, wind = 25.0, max = 5.0, min = 5.0))).score
        assertEquals(20, score(0.39))
        assertEquals(80, score(0.4))
        assertEquals(80, score(2.5))
        assertEquals(30, score(2.51))
    }

    @Test
    fun `surf null wave is neutral rather than flat sea`() {
        val unknown = SurfScorer().score(ctx(day(wave = null, wind = 25.0, max = 5.0, min = 5.0))).score
        val flat = SurfScorer().score(ctx(day(wave = 0.0, wind = 25.0, max = 5.0, min = 5.0))).score
        assertEquals(45, unknown)
        assertTrue(unknown > flat)
    }

    @Test
    fun `surf wind and temperature boundaries`() {
        val s = SurfScorer()
        fun score(wind: Double, t: Double) = s.score(ctx(day(wave = 0.0, wind = wind, max = t, min = t))).score
        // wave 0 -> 45 - 25 = 20 base
        assertEquals(35, score(19.9, 10.0))
        assertEquals(20, score(20.0, 10.0))
        assertEquals(20, score(35.0, 10.0))
        assertEquals(0, score(35.1, 10.0)) // 20 - 30 clamped
        assertEquals(30, score(20.0, 18.0))
    }

    // --- Ski ---

    @Test
    fun `ski applicability by elevation or snow`() {
        val s = SkiScorer()
        assertTrue(s.isApplicable(ctx(day(), location(elevation = 800.0))))
        assertFalse(s.isApplicable(ctx(day(), location(elevation = 799.9))))
        assertFalse(s.isApplicable(ctx(day(), location(elevation = null))))
        assertTrue(s.isApplicable(ctx(day(snow = 0.1), location(elevation = null))))
    }

    @Test
    fun `ski at exactly zero degrees counts as freezing`() {
        // base 20 + 30 freezing bonus
        assertEquals(50, SkiScorer().score(ctx(day(max = 0.0, min = 0.0))).score)
        assertEquals(20, SkiScorer().score(ctx(day(max = 0.1, min = 0.1))).score)
    }

    @Test
    fun `ski snow and melt boundaries and clamp`() {
        val s = SkiScorer()
        assertEquals(100, s.score(ctx(day(max = -5.0, min = -5.0, snow = 3.0))).score) // 20+50+30
        assertEquals(75, s.score(ctx(day(max = -5.0, min = -5.0, snow = 2.9))).score) // 20+25+30
        assertEquals(20, s.score(ctx(day(max = 6.0, min = 6.0))).score) // > 6 not reached
        assertEquals(0, s.score(ctx(day(max = 6.1, min = 6.1))).score) // 20-40 clamped
    }

    // --- Outdoor ---

    @Test
    fun `outdoor mild dry day is 90 and bounds hold`() {
        val s = OutdoorSightseeingScorer()
        assertEquals(90, s.score(ctx(day(max = 20.0, min = 20.0))).score)
        assertEquals(90, s.score(ctx(day(max = 14.0, min = 14.0))).score)
        assertEquals(55, s.score(ctx(day(max = 13.9, min = 13.9))).score)
        assertEquals(90, s.score(ctx(day(max = 26.0, min = 26.0))).score)
        assertEquals(55, s.score(ctx(day(max = 26.1, min = 26.1))).score)
    }

    @Test
    fun `outdoor penalties at thresholds and clamp to zero`() {
        val s = OutdoorSightseeingScorer()
        assertEquals(90, s.score(ctx(day(precip = 5.0))).score)
        assertEquals(45, s.score(ctx(day(precip = 5.1))).score)
        assertEquals(55, s.score(ctx(day(max = 32.0, min = 32.0))).score)
        assertEquals(25, s.score(ctx(day(max = 32.1, min = 32.1))).score)
        assertEquals(90, s.score(ctx(day(wind = 35.0))).score)
        assertEquals(75, s.score(ctx(day(wind = 35.1))).score)
        assertEquals(0, s.score(ctx(day(max = 40.0, min = 40.0, precip = 20.0, wind = 60.0))).score) // 55-45-30-15
    }

    // --- Indoor ---

    @Test
    fun `indoor boundaries and clamp`() {
        val s = IndoorSightseeingScorer()
        assertEquals(45, s.score(ctx(day(precip = 4.0, snow = 1.0, min = 4.0))).score)
        assertEquals(80, s.score(ctx(day(precip = 4.1, min = 4.0))).score)
        assertEquals(80, s.score(ctx(day(snow = 1.1, min = 4.0))).score)
        assertEquals(60, s.score(ctx(day(min = 3.9))).score)
        assertEquals(95, s.score(ctx(day(precip = 10.0, min = -3.0))).score)
    }

    @Test
    fun `all scores stay within 0 to 100`() {
        val scorers = listOf(SurfScorer(), SkiScorer(), OutdoorSightseeingScorer(), IndoorSightseeingScorer())
        for (t in listOf(-40.0, 0.0, 15.0, 45.0)) for (p in listOf(0.0, 50.0)) for (w in listOf(0.0, 90.0))
            for (wave in listOf(null, 0.0, 1.0, 9.0)) for (snow in listOf(0.0, 30.0)) {
                val c = ctx(day(max = t, min = t, precip = p, wind = w, wave = wave, snow = snow))
                scorers.forEach { assertTrue(it.score(c).score in 0..100) }
            }
    }
}
