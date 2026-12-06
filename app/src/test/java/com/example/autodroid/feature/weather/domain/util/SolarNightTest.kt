package com.example.autodroid.feature.weather.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class SolarNightTest {

    private fun utc(s: String) = Instant.parse(s)

    @Test
    fun `equinox noon is day and midnight is night at Greenwich`() {
        assertFalse(SolarNight.isNightAt(51.5, 0.0, utc("2026-03-20T12:00:00Z")))
        assertTrue(SolarNight.isNightAt(51.5, 0.0, utc("2026-03-20T00:00:00Z")))
    }

    @Test
    fun `longitude shifts local day`() {
        // 12:00 UTC is local midnight at 180 degrees
        assertTrue(SolarNight.isNightAt(0.0, 180.0, utc("2026-03-20T12:00:00Z")))
        assertFalse(SolarNight.isNightAt(0.0, 180.0, utc("2026-03-20T00:00:00Z")))
    }

    @Test
    fun `sun between minus 0_833 and 0 degrees still counts as day (refraction)`() {
        val start = utc("2026-03-20T04:00:00Z")
        val instant = (0..240).map { start.plusSeconds(it * 60L) }
            .first { solarElevationDegrees(0.0, 0.0, it) > -0.8 && solarElevationDegrees(0.0, 0.0, it) < -0.1 }
        assertTrue(solarElevationDegrees(0.0, 0.0, instant) < 0.0)
        assertFalse(SolarNight.isNightAt(0.0, 0.0, instant))
        // a few minutes earlier the sun is well below -0.833
        assertTrue(SolarNight.isNightAt(0.0, 0.0, instant.minusSeconds(15 * 60L)))
    }

    @Test
    fun `polar day and polar night`() {
        assertFalse(SolarNight.isNightAt(80.0, 0.0, utc("2026-06-21T00:00:00Z")))
        assertTrue(SolarNight.isNightAt(80.0, 0.0, utc("2026-12-21T12:00:00Z")))
    }

    @Test
    fun `elevation near equinox noon on the equator is close to 90`() {
        assertEquals(90.0, solarElevationDegrees(0.0, 0.0, utc("2026-03-20T12:00:00Z")), 3.0)
    }

    @Test
    fun `clock fallback boundaries`() {
        val z = ZoneId.of("UTC")
        assertTrue(SolarNight.isNightByLocalClock(ZonedDateTime.of(2026, 1, 1, 5, 59, 0, 0, z)))
        assertFalse(SolarNight.isNightByLocalClock(ZonedDateTime.of(2026, 1, 1, 6, 0, 0, 0, z)))
        assertFalse(SolarNight.isNightByLocalClock(ZonedDateTime.of(2026, 1, 1, 18, 59, 0, 0, z)))
        assertTrue(SolarNight.isNightByLocalClock(ZonedDateTime.of(2026, 1, 1, 19, 0, 0, 0, z)))
        assertTrue(SolarNight.isNightNow(null, null, utc("2026-01-01T22:00:00Z"), z))
    }
}
