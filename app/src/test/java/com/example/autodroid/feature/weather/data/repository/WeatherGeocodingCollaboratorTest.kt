package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.fake.DirectTransactionRunner
import com.example.autodroid.feature.weather.data.fake.FakeWeatherDao
import com.example.autodroid.feature.weather.data.remote.GeocodingApi
import com.example.autodroid.feature.weather.data.remote.NominatimApi
import com.example.autodroid.feature.weather.data.remote.dto.GeocodingResponse
import com.example.autodroid.feature.weather.data.remote.dto.NominatimAddress
import com.example.autodroid.feature.weather.data.remote.dto.NominatimResponse
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.Result
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Clock

class WeatherGeocodingCollaboratorTest {

    private lateinit var nominatimApi: NominatimApi
    private lateinit var geocodingApi: GeocodingApi
    private lateinit var collaborator: WeatherGeocodingCollaborator

    @Before
    fun setup() {
        nominatimApi = mockk()
        geocodingApi = mockk()
        coEvery { geocodingApi.searchCity(any(), any(), any(), any()) } returns GeocodingResponse(results = null)
        coEvery { nominatimApi.reverseGeocode(any(), any(), any(), any(), any(), any()) } answers {
            nominatim(placeId = 77L, lat = firstArg(), lon = secondArg())
        }
        val history = WeatherHistoryCollaborator(FakeWeatherDao(), DirectTransactionRunner, Clock.systemUTC())
        collaborator = WeatherGeocodingCollaborator(geocodingApi, nominatimApi, history)
    }

    @Test
    fun `reverse geocode reuses the cached answer for nearby fixes`() = runTest {
        val first = collaborator.reverseGeocode(38.72231, -9.13931)
        val second = collaborator.reverseGeocode(38.72240, -9.13940) // same ~1 km cell

        assertTrue(first is Result.Success)
        assertEquals((first as Result.Success).data, (second as Result.Success).data)
        coVerify(exactly = 1) { nominatimApi.reverseGeocode(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `reverse geocode in a different cell calls Nominatim again`() = runTest {
        collaborator.reverseGeocode(38.72, -9.14)
        collaborator.reverseGeocode(41.15, -8.63)

        coVerify(exactly = 2) { nominatimApi.reverseGeocode(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `failures are not cached`() = runTest {
        coEvery { nominatimApi.reverseGeocode(any(), any(), any(), any(), any(), any()) } throws IOException("down") andThen
            nominatim(placeId = 77L, lat = 38.72, lon = -9.14)

        val failed = collaborator.reverseGeocode(38.72, -9.14)
        val retried = collaborator.reverseGeocode(38.72, -9.14)

        assertTrue(failed is Result.Error)
        assertTrue(retried is Result.Success)
    }

    @Test
    fun `cache is LRU-bounded`() {
        val cache = ReverseGeocodeCache(maxEntries = 2)
        val loc = Location(1L, "A", 0.0, 0.0, null, null)
        cache.put(ReverseGeocodeCache.keyFor(1.0, 1.0), loc)
        cache.put(ReverseGeocodeCache.keyFor(2.0, 2.0), loc)
        cache.get(ReverseGeocodeCache.keyFor(1.0, 1.0)) // touch → most recent
        cache.put(ReverseGeocodeCache.keyFor(3.0, 3.0), loc)

        assertEquals(2, cache.size)
        assertEquals(loc, cache.get(ReverseGeocodeCache.keyFor(1.0, 1.0)))
        assertEquals(null, cache.get(ReverseGeocodeCache.keyFor(2.0, 2.0)))
    }

    @Test
    fun `cache key rounds to two decimals`() {
        assertEquals(ReverseGeocodeCache.keyFor(38.7249, -9.1301), ReverseGeocodeCache.keyFor(38.7201, -9.1349))
        assertNotEquals(ReverseGeocodeCache.keyFor(38.72, -9.13), ReverseGeocodeCache.keyFor(38.73, -9.13))
    }

    private fun nominatim(placeId: Long, lat: Double, lon: Double) = NominatimResponse(
        placeId = placeId,
        lat = lat.toString(),
        lon = lon.toString(),
        address = NominatimAddress(city = "Lisbon", country = "Portugal", countryCode = "pt")
    )
}
