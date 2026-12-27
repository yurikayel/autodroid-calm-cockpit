package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyCitiesTest {

    private fun loc(id: Long, name: String, lat: Double, lon: Double, pop: Long = 500_000, country: String = "C") =
        Location(id, name, lat, lon, country, null, population = pop)

    @Test
    fun `haversine matches known distances and is finite for antipodes`() {
        // Paris - London ~ 344 km
        assertEquals(344.0, NearbyCities.haversineKm(48.8566, 2.3522, 51.5074, -0.1278), 5.0)
        assertEquals(0.0, NearbyCities.haversineKm(10.0, 10.0, 10.0, 10.0), 1e-9)
        val antipodal = NearbyCities.haversineKm(0.0, 0.0, 0.0, 180.0)
        assertFalse(antipodal.isNaN())
        assertEquals(20015.0, antipodal, 20.0)
        // Sweep many exact antipodes, where rounding can push the chord above 1.
        for (lat in -85..85 step 5) for (lon in -170..170 step 17) {
            val d = NearbyCities.haversineKm(lat.toDouble(), lon.toDouble(), -lat.toDouble(), lon + 180.0)
            assertFalse("($lat,$lon)", d.isNaN())
            assertEquals(20015.0, d, 20.0)
        }
    }

    @Test
    fun `selects within radius, excludes origin, small and far cities, sorted by population`() {
        val origin = loc(1, "Origin", 0.0, 0.0)
        val candidates = listOf(
            origin,
            loc(2, "Small", 0.0, 1.0, pop = 10_000),
            loc(3, "TooClose", 0.0, 0.05),
            loc(4, "Far", 0.0, 10.0),
            loc(5, "Mid", 0.0, 1.0, pop = 600_000),
            loc(6, "Big", 1.0, 0.0, pop = 2_000_000),
            loc(7, "SameName", 0.0, 1.0, country = "C").copy(name = "origin")
        )
        assertEquals(listOf("Big", "Mid"), NearbyCities.select(origin, candidates).map { it.name })
        assertEquals(listOf("Big"), NearbyCities.select(origin, candidates, limit = 1).map { it.name })
    }

    @Test
    fun `duplicate place keys collapse`() {
        val origin = loc(1, "Origin", 0.0, 0.0)
        val result = NearbyCities.select(origin, listOf(loc(2, "Dup", 0.0, 1.0), loc(3, "dup", 0.0, 1.0)))
        assertTrue(result.size == 1)
    }
}
