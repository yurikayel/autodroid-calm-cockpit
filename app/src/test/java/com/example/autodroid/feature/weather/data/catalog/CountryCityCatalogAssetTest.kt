package com.example.autodroid.feature.weather.data.catalog

import com.example.autodroid.feature.weather.domain.usecase.CountryCityCatalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the bundled `country_cities.json` that country warming depends on. */
class CountryCityCatalogAssetTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun assetText(): String {
        // Gradle runs unit tests with the module directory as working dir.
        val file = listOf("src/main/assets", "app/src/main/assets")
            .map { File(it, CountryCityCatalogLoader.ASSET_NAME) }
            .firstOrNull { it.exists() }
        checkNotNull(file) { "country_cities.json not found in src/main/assets" }
        return file.readText()
    }

    @Test
    fun `bundled asset parses and covers every supported country`() {
        val entries = CountryCityCatalogLoader.parse(json, assetText())
        val catalog = CountryCityCatalog(entries)

        val countries = entries.map { it.countryCode }.toSet()
        assertTrue("expected ≥ 15 countries, got $countries", countries.size >= 15)
        countries.forEach { code ->
            val cities = catalog.citiesFor(code)
            assertTrue("$code has no cities", cities.isNotEmpty())
            assertTrue("$code has no capital first", cities.first().featureCode == "PPLA")
            assertTrue(
                "$code is not a known country name",
                catalog.isoForCountryName(cities.first().country) == code
            )
        }
    }

    @Test
    fun `bundled asset rows are sane`() {
        val entries = CountryCityCatalogLoader.parse(json, assetText())
        entries.forEach { e ->
            assertTrue("${e.name} lat", e.latitude in -90.0..90.0)
            assertTrue("${e.name} lon", e.longitude in -180.0..180.0)
            assertTrue("${e.name} population", e.population > 0)
            assertEquals("${e.name} code", 2, e.countryCode.length)
            assertTrue("${e.name} blank", e.name.isNotBlank())
        }
        val keys = entries.map { it.countryCode to it.name }
        assertEquals("duplicate rows", keys.size, keys.toSet().size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `malformed json throws IllegalArgumentException (caught by the loader)`() {
        CountryCityCatalogLoader.parse(json, """[{"countryCode": "PT", "name": }]""")
    }
}
