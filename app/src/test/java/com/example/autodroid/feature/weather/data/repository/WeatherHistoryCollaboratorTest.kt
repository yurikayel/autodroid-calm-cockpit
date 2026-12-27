package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.fake.DirectTransactionRunner
import com.example.autodroid.feature.weather.data.fake.FakeWeatherDao
import com.example.autodroid.feature.weather.data.fake.locationEntity
import com.example.autodroid.feature.weather.data.local.WeatherTransactionRunner
import com.example.autodroid.feature.weather.data.local.dao.WeatherDao
import com.example.autodroid.feature.weather.domain.model.Location
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class WeatherHistoryCollaboratorTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC)
    private lateinit var dao: FakeWeatherDao
    private lateinit var collaborator: WeatherHistoryCollaborator

    private val springfieldIl = Location(
        id = 4250542L, name = "Springfield", latitude = 39.7817, longitude = -89.6501,
        country = "United States", admin1 = "Illinois"
    )
    private val springfieldMo = Location(
        id = 4409896L, name = "Springfield", latitude = 37.2090, longitude = -93.2923,
        country = "United States", admin1 = "Missouri"
    )

    @Before
    fun setup() {
        dao = FakeWeatherDao()
        collaborator = WeatherHistoryCollaborator(dao, DirectTransactionRunner, clock)
    }

    @Test
    fun `rekey - mergeViewedLocation prefers incoming positive ID over existing negative ID`() = runTest {
        val mockDao = mockk<WeatherDao>(relaxed = true)
        val mocked = WeatherHistoryCollaborator(mockDao, DirectTransactionRunner, clock)
        val incoming = Location(id = 123L, name = "London", latitude = 51.5, longitude = -0.1, country = "GB", admin1 = null)
        coEvery { mockDao.getLocation(incoming.id) } returns null
        coEvery { mockDao.findLocationsNear(any(), any(), any()) } returns listOf(
            locationEntity(id = -999L, name = "London", latitude = 51.5, longitude = -0.1, country = "GB")
        )

        mocked.markLocationViewed(incoming)

        coVerify(exactly = 1) { mockDao.rekeyLocation(-999L, match { it.id == 123L }) }
    }

    @Test
    fun `evict - removes unviewed first then least recently viewed, inside one transaction`() = runTest {
        var transactions = 0
        val countingRunner = object : WeatherTransactionRunner {
            override suspend fun <T> inTransaction(block: suspend () -> T): T {
                transactions++
                return block()
            }
        }
        val evicting = WeatherHistoryCollaborator(dao, countingRunner, clock)
        val max = WeatherHistoryCollaborator.MAX_CACHED_LOCATIONS
        // max viewed rows + 1 unviewed row + 1 extra viewed row = max + 2.
        repeat(max + 1) { i -> dao.insertLocation(locationEntity(id = i + 1L, lastViewedAt = 1_000L + i)) }
        dao.insertLocation(locationEntity(id = 9_999L, lastUpdated = 5L, lastViewedAt = 0L))

        evicting.evictStaleLocationsIfNeeded()

        assertEquals(1, transactions)
        assertEquals(max, dao.getLocationCount())
        assertNull("unviewed prefetch row goes first", dao.getLocation(9_999L))
        assertNull("then the least recently viewed", dao.getLocation(1L))
        assertTrue(dao.getLocation(2L) != null)
    }

    @Test
    fun `evict - no-op under capacity`() = runTest {
        dao.insertLocation(locationEntity(id = 1L))
        collaborator.evictStaleLocationsIfNeeded()
        assertEquals(1, dao.getLocationCount())
    }

    @Test
    fun `backfill - backfillCountryCode updates DAO if existing code is blank`() = runTest {
        dao.insertLocation(locationEntity(id = 10L))
        collaborator.backfillCountryCode(10L, " GB ", null)
        assertEquals("GB", dao.getLocation(10L)?.countryCode)
    }

    @Test
    fun `name+country - matches a nearby seed of the same city outside the proximity box`() = runTest {
        // Catalog vs GeoNames centroid for one city, ~11 km apart: same city, must merge.
        dao.insertLocation(locationEntity(id = -200_001L, name = "London", latitude = 51.5074, longitude = -0.1278, country = "GB"))
        val search = Location(id = -5L, name = "London", latitude = 51.6074, longitude = -0.1278, country = "GB", admin1 = null)

        assertEquals(-200_001L, collaborator.findDuplicateLocation(search)?.id)
    }

    @Test
    fun `name+country - homonyms hundreds of km apart are NOT the same city`() = runTest {
        dao.insertLocation(springfieldIl.toRow())

        assertNull(collaborator.findDuplicateLocation(springfieldMo))
        assertEquals(springfieldMo.id, collaborator.resolveCanonicalLocation(springfieldMo).id)
    }

    @Test
    fun `name+country - synthetic homonym id is not reused for a distant city`() = runTest {
        // Even with negative (synthetic) ids on both sides, distance keeps them apart.
        dao.insertLocation(springfieldIl.copy(id = -200_050L).toRow())
        val moSynthetic = springfieldMo.copy(id = -1_000_123L)

        assertEquals(-1_000_123L, collaborator.resolveCanonicalLocation(moSynthetic).id)
    }

    @Test
    fun `markLocationViewed - homonyms keep two separate rows`() = runTest {
        collaborator.markLocationViewed(springfieldIl)
        collaborator.markLocationViewed(springfieldMo)

        assertEquals(setOf(springfieldIl.id, springfieldMo.id), dao.allLocations.map { it.id }.toSet())
    }

    @Test
    fun `proximity - distinct positive GeoNames ids are never merged`() = runTest {
        // Two real GeoNames places 2 km apart (city and its suburb).
        dao.insertLocation(locationEntity(id = 100L, name = "Lisbon", latitude = 38.7223, longitude = -9.1393))
        val suburb = Location(id = 200L, name = "Amadora-ish", latitude = 38.7300, longitude = -9.1500, country = "Portugal", admin1 = null)

        assertNull(collaborator.findDuplicateLocation(suburb))
    }

    @Test
    fun `proximity - Nominatim synthetic id resolves to the nearest stored row`() = runTest {
        dao.insertLocation(locationEntity(id = 100L, name = "Lisbon", latitude = 38.7223, longitude = -9.1393))
        dao.insertLocation(locationEntity(id = 101L, name = "Far", latitude = 38.7600, longitude = -9.1800, lastViewedAt = 99L))
        val pin = Location(id = -1_000_555L, name = "Lisboa", latitude = 38.7230, longitude = -9.1400, country = "Portugal", admin1 = null)

        assertEquals(100L, collaborator.resolveCanonicalLocation(pin).id)
    }

    @Test
    fun `proximity - distinct catalog cities with different names are never merged`() = runTest {
        // Catalog seeds (country_cities.json): Kópavogur is 4.1 km from Reykjavík and
        // Hafnarfjörður 5.2 km from Kópavogur — all inside the proximity box.
        val reykjavik = Location(-200_100L, "Reykjavík", 64.1466, -21.9426, "Iceland", null)
        val kopavogur = Location(-200_101L, "Kópavogur", 64.1123, -21.9123, "Iceland", null)
        val hafnarfjordur = Location(-200_102L, "Hafnarfjörður", 64.0671, -21.9377, "Iceland", null)

        collaborator.markLocationViewed(reykjavik)
        collaborator.markLocationViewed(kopavogur)
        collaborator.markLocationViewed(hafnarfjordur)

        // Another curated seed between them (Garðabær) does not attach to any of the three.
        assertNull(collaborator.findDuplicateLocation(Location(-200_103L, "Garðabær", 64.0889, -21.9220, "Iceland", null)))
        assertEquals(
            setOf(reykjavik.id, kopavogur.id, hafnarfjordur.id),
            dao.allLocations.map { it.id }.toSet()
        )
    }

    @Test
    fun `proximity - hub and catalog seeds of the same city still merge`() = runTest {
        dao.insertLocation(locationEntity(id = -102L, name = "Lisbon", latitude = 38.7223, longitude = -9.1393, country = "Portugal"))
        val catalogLisbon = Location(-200_050L, "Lisbon", 38.7169, -9.1399, "Portugal", null)

        assertEquals(-102L, collaborator.findDuplicateLocation(catalogLisbon)?.id)
    }

    @Test
    fun `proximity - Nominatim pin still merges into a nearby catalog city with another name`() = runTest {
        dao.insertLocation(locationEntity(id = -200_100L, name = "Reykjavík", latitude = 64.1466, longitude = -21.9426, country = "Iceland"))
        val pin = Location(-1_000_777L, "Miðborg", 64.1470, -21.9400, "Iceland", null)

        assertEquals(-200_100L, collaborator.findDuplicateLocation(pin)?.id)
    }

    @Test
    fun `markLocationViewed - concurrent views of one new city create a single row`() = runTest {
        val gps = Location(id = -1_000_001L, name = "Porto", latitude = 41.1579, longitude = -8.6291, country = "Portugal", admin1 = null)
        val pinNearby = gps.copy(id = -1_000_002L, latitude = 41.1585)
        val slowDao = object : WeatherDao by dao {
            override suspend fun findLocationsNear(latitude: Double, longitude: Double, delta: Double) =
                dao.findLocationsNear(latitude, longitude, delta).also { yield() }
        }
        val racing = WeatherHistoryCollaborator(slowDao, DirectTransactionRunner, clock)

        listOf(async { racing.markLocationViewed(gps) }, async { racing.markLocationViewed(pinNearby) }).awaitAll()

        assertEquals(1, dao.getLocationCount())
    }

    private fun Location.toRow() = locationEntity(
        id = id, name = name, latitude = latitude, longitude = longitude, country = country.orEmpty()
    )
}
