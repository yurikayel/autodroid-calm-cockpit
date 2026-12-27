package com.example.autodroid.feature.weather.ui.util

import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.util.toIsoCountryCode
import java.util.Locale

/**
 * Country shown for [this] location. Prefers the ISO [Location.countryCode] (hub, catalog and
 * geocoder cities all carry it) rendered in [locale]; falls back to the stored [Location.country]
 * name when the code is missing or unknown to the platform.
 */
fun Location.countryLabel(locale: Locale = Locale.getDefault()): String? {
    val code = countryCode.toIsoCountryCode()?.takeIf { it.length == 2 }
    val localized = code?.let { iso ->
        runCatching { Locale.Builder().setRegion(iso).build().getDisplayCountry(locale) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() && !it.equals(iso, ignoreCase = true) }
    }
    return localized ?: country?.takeIf { it.isNotBlank() }
}

/** "Region, Country" line under a city name; empty when neither is known. */
fun Location.regionSubtitle(locale: Locale = Locale.getDefault()): String =
    listOfNotNull(admin1, countryLabel(locale))
        .filter { it.isNotBlank() }
        .joinToString(", ")

/** "City, Region, Country" using [countryLabel] for the country part. */
fun Location.uiDisplayName(locale: Locale = Locale.getDefault()): String =
    listOf(name, regionSubtitle(locale))
        .filter { it.isNotBlank() }
        .joinToString(", ")
