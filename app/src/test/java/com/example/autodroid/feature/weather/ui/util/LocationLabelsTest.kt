package com.example.autodroid.feature.weather.ui.util

import com.example.autodroid.feature.weather.domain.model.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LocationLabelsTest {

    private fun location(country: String?, code: String?, admin1: String? = null) =
        Location(1, "Porto", 41.15, -8.61, country, admin1, countryCode = code)

    @Test
    fun `country code wins and is localized`() {
        assertEquals("Portugal", location("Portugal", "PT").countryLabel(Locale.ENGLISH))
        assertEquals("Allemagne", location("Germany", "de").countryLabel(Locale.FRENCH))
    }

    @Test
    fun `falls back to stored name without a usable code`() {
        assertEquals("Portugal", location("Portugal", null).countryLabel(Locale.ENGLISH))
        assertEquals("Portugal", location("Portugal", "  ").countryLabel(Locale.ENGLISH))
        assertEquals("Portugal", location("Portugal", "XX1").countryLabel(Locale.ENGLISH))
        assertNull(location(null, null).countryLabel(Locale.ENGLISH))
    }

    @Test
    fun `subtitle and display name skip missing parts`() {
        assertEquals("Norte, Portugal", location(null, "PT", "Norte").regionSubtitle(Locale.ENGLISH))
        assertEquals("", location(null, null).regionSubtitle(Locale.ENGLISH))
        assertEquals("Porto", location(null, null).uiDisplayName(Locale.ENGLISH))
        assertEquals("Porto, Portugal", location(null, "PT").uiDisplayName(Locale.ENGLISH))
    }
}
