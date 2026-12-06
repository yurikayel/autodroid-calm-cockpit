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
            assertEquals(it.name, COUNTRY_NAMES[it.countryCode], it.country)
        }
    }

    @Test
    fun `featured is a subset of all`() {
        assertTrue(HubCities.featured.isNotEmpty())
        assertTrue(HubCities.all.containsAll(HubCities.featured))
    }
}
