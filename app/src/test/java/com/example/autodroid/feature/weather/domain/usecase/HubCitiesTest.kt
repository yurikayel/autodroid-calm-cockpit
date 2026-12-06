package com.example.autodroid.feature.weather.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubCitiesTest {

    @Test
    fun `place keys and ids are unique`() {
        assertEquals(HubCities.all.size, HubCities.all.map { it.placeKey }.toSet().size)
        assertEquals(HubCities.all.size, HubCities.all.map { it.id }.toSet().size)
    }

    @Test
    fun `every hub has an ISO country code matching its country`() {
        HubCities.all.forEach {
            assertNotNull(it.name, it.countryCode)
            assertEquals(2, it.countryCode!!.length)
            assertTrue(it.name, COUNTRY_NAMES.containsKey(it.countryCode))
        }
    }

    @Test
    fun `known cities map to explicit ISO codes`() {
        val expected = mapOf(
            "Zermatt" to "CH", "Aspen" to "US", "Chamonix" to "FR", "Reykjavik" to "IS",
            "Rio de Janeiro" to "BR", "London" to "GB", "Cape Town" to "ZA", "Tokyo" to "JP"
        )
        expected.forEach { (name, code) ->
            assertEquals(name, code, HubCities.all.single { it.name == name }.countryCode)
        }
    }

    @Test
    fun `featured is a subset of all`() {
        assertTrue(HubCities.featured.isNotEmpty())
        assertTrue(HubCities.all.containsAll(HubCities.featured))
    }
}
