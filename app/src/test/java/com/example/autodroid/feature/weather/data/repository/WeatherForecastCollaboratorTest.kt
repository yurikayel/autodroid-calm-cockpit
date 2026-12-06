package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.fake.DirectTransactionRunner
import com.example.autodroid.feature.weather.data.fake.FakeWeatherDao
import com.example.autodroid.feature.weather.data.fake.locationEntity
import com.example.autodroid.feature.weather.data.image.PlaceImagePrefetcher
import com.example.autodroid.feature.weather.data.local.entity.DailyForecastEntity
import com.example.autodroid.feature.weather.data.remote.ForecastApi
import com.example.autodroid.feature.weather.data.remote.MarineApi
import com.example.autodroid.feature.weather.data.remote.WikipediaPlaceImageResolver
import com.example.autodroid.feature.weather.data.remote.dto.DailyForecastDto
import com.example.autodroid.feature.weather.data.remote.dto.ForecastResponse
import com.example.autodroid.feature.weather.domain.model.AppError
import com.example.autodroid.feature.weather.domain.model.CachePolicy
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.Result
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class WeatherForecastCollaboratorTest {

    private val start = Instant.parse("2026-12-06T12:00:00Z")
    private val clock = MutableClock(start)

    private lateinit var dao: FakeWeatherDao
    private lateinit var forecastApi: ForecastApi
    private lateinit var marineApi: MarineApi
    private lateinit var imageResolver: WikipediaPlaceImageResolver
    private lateinit var collaborator: WeatherForecastCollaborator

    private val lisbon = Location(
        id = 2267057L, name = "Lisbon", latitude = 38.7223, longitude = -9.1393,
        country = "Portugal", admin1 = "Lisbon", countryCode = "PT"
    )

    @Before
    fun setup() {
        dao = FakeWeatherDao()
        forecastApi = mockk()
        marineApi = mockk()
        imageResolver = mockk()
        coEvery { marineApi.getMarine(any(), any(), any(), any()) } throws IOException("no marine")
        coEvery { imageResolver.resolve(any(), any()) } returns "https://img/lisbon.jpg"
        coEvery { forecastApi.getForecast(any(), any(), any(), any()) } returns response()
        val history = WeatherHistoryCollaborator(dao, DirectTransactionRunner, clock)
        collaborator = WeatherForecastCollaborator(
            forecastApi = forecastApi,
            marineApi = marineApi,
            placeImageResolver = imageResolver,
            placeImagePrefetcher = mockk<PlaceImagePrefetcher>(relaxed = true),
            weatherDao = dao,
            historyCollaborator = history,
            transactionRunner = DirectTransactionRunner,
            clock = clock
        )
    }

    @Test
    fun `refresh persists location and days stamped with the injected clock`() = runTest {
        val result = collaborator.refreshForecast(lisbon, force = false)

        assertTrue(result is Result.Success)
        val row = dao.getLocation(lisbon.id)!!
        assertEquals(start.toEpochMilli(), row.lastUpdated)
        assertEquals("PT", row.countryCode)
        assertEquals(listOf("2026-12-06", "2026-12-07"), dao.getDailyForecasts(lisbon.id).map { it.date })
    }

    @Test
    fun `fresh cache within TTL skips the network`() = runTest {
        collaborator.refreshForecast(lisbon, force = false)
        clock.advance(CachePolicy.WEATHER_TTL_MS - 1)

        collaborator.refreshForecast(lisbon, force = false)

        coVerify(exactly = 1) { forecastApi.getForecast(any(), any(), any(), any()) }
    }

    @Test
    fun `stale cache past TTL refetches`() = runTest {
        collaborator.refreshForecast(lisbon, force = false)
        clock.advance(CachePolicy.WEATHER_TTL_MS)

        collaborator.refreshForecast(lisbon, force = false)

        coVerify(exactly = 2) { forecastApi.getForecast(any(), any(), any(), any()) }
    }

    @Test
    fun `force refetches even when fresh`() = runTest {
        collaborator.refreshForecast(lisbon, force = false)
        clock.advance(1_000)

        collaborator.refreshForecast(lisbon, force = true)

        coVerify(exactly = 2) { forecastApi.getForecast(any(), any(), any(), any()) }
    }

    @Test
    fun `refresh preserves lastViewedAt written by the user`() = runTest {
        dao.insertLocation(locationEntity(id = lisbon.id, name = "Lisbon", latitude = lisbon.latitude, longitude = lisbon.longitude, lastViewedAt = 42L))

        collaborator.refreshForecast(lisbon, force = true)

        assertEquals(42L, dao.getLocation(lisbon.id)?.lastViewedAt)
    }

    @Test
    fun `http 404 maps to NotFound and keeps the old cache`() = runTest {
        dao.insertLocation(locationEntity(id = lisbon.id, name = "Lisbon", latitude = lisbon.latitude, longitude = lisbon.longitude))
        dao.insertDailyForecasts(listOf(oldDay()))
        coEvery { forecastApi.getForecast(any(), any(), any(), any()) } throws httpError(404)

        val result = collaborator.refreshForecast(lisbon, force = true)

        assertEquals(AppError.ApiError.NotFound, (result as Result.Error).error)
        assertEquals(listOf(oldDay()), dao.getDailyForecasts(lisbon.id))
    }

    @Test
    fun `offline maps to NoConnectivity`() = runTest {
        coEvery { forecastApi.getForecast(any(), any(), any(), any()) } throws java.net.UnknownHostException()

        val result = collaborator.refreshForecast(lisbon, force = false)

        assertEquals(AppError.NetworkError.NoConnectivity, (result as Result.Error).error)
    }

    @Test
    fun `a core gap ends the day list instead of zero-filling it`() = runTest {
        coEvery { forecastApi.getForecast(any(), any(), any(), any()) } returns response(
            dates = listOf("2026-12-06", "2026-12-07", "2026-12-08"),
            // Third day lacks weather code / temperatures (truncated arrays).
            codes = listOf(61, 3),
            max = listOf(18.0, 17.0),
            min = listOf(11.0, 10.0)
        )

        collaborator.refreshForecast(lisbon, force = false)

        val days = dao.getDailyForecasts(lisbon.id)
        assertEquals(listOf("2026-12-06", "2026-12-07"), days.map { it.date })
        assertTrue(days.none { it.weatherCode == 0 })
    }

    @Test
    fun `missing core on day 0 fails transiently and keeps the cache`() = runTest {
        dao.insertLocation(locationEntity(id = lisbon.id, name = "Lisbon", latitude = lisbon.latitude, longitude = lisbon.longitude))
        dao.insertDailyForecasts(listOf(oldDay()))
        coEvery { forecastApi.getForecast(any(), any(), any(), any()) } returns response(codes = emptyList())

        val result = collaborator.refreshForecast(lisbon, force = true)

        assertTrue((result as Result.Error).error is AppError.NetworkError.Unknown)
        assertEquals(listOf(oldDay()), dao.getDailyForecasts(lisbon.id))
    }

    @Test
    fun `concurrent refreshes of one city share a single network call`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { forecastApi.getForecast(any(), any(), any(), any()) } coAnswers {
            gate.await()
            response()
        }

        val calls = List(3) { async { collaborator.refreshForecast(lisbon, force = false) } }
        gate.complete(Unit)
        val results = calls.awaitAll()

        assertTrue(results.all { it is Result.Success })
        coVerify(exactly = 1) { forecastApi.getForecast(any(), any(), any(), any()) }
    }

    @Test
    fun `homonyms keep separate forecasts`() = runTest {
        val il = Location(4250542L, "Springfield", 39.7817, -89.6501, "United States", "Illinois")
        val mo = Location(4409896L, "Springfield", 37.2090, -93.2923, "United States", "Missouri")
        coEvery { forecastApi.getForecast(il.latitude, il.longitude, any(), any()) } returns response(max = listOf(1.0, 2.0))
        coEvery { forecastApi.getForecast(mo.latitude, mo.longitude, any(), any()) } returns response(max = listOf(9.0, 9.5))

        collaborator.refreshForecast(il, force = false)
        collaborator.refreshForecast(mo, force = false)

        assertEquals(listOf(1.0, 2.0), dao.getDailyForecasts(il.id).map { it.maxTemp })
        assertEquals(listOf(9.0, 9.5), dao.getDailyForecasts(mo.id).map { it.maxTemp })
    }

    private fun oldDay() = DailyForecastEntity(
        locationId = lisbon.id, date = "2026-12-01", maxTemp = 15.0, minTemp = 9.0,
        weatherCode = 2, precipitationSum = 0.0, maxWindSpeed = 10.0, snowfallSum = 0.0
    )

    private fun response(
        dates: List<String> = listOf("2026-12-06", "2026-12-07"),
        codes: List<Int> = listOf(61, 3),
        max: List<Double> = listOf(18.0, 17.0),
        min: List<Double> = listOf(11.0, 10.0)
    ) = ForecastResponse(
        latitude = 0.0,
        longitude = 0.0,
        timezone = "UTC",
        daily = DailyForecastDto(
            time = dates,
            weatherCode = codes,
            temperature2mMax = max,
            temperature2mMin = min,
            precipitationSum = dates.map { 1.0 },
            snowfallSum = dates.map { 0.0 },
            windSpeed10mMax = dates.map { 20.0 }
        )
    )

    private fun httpError(code: Int) =
        HttpException(Response.error<Any>(code, "".toResponseBody(null)))
}

/** Settable [Clock] for TTL tests. */
class MutableClock(private var instant: Instant) : Clock() {
    fun advance(millis: Long) {
        instant = instant.plusMillis(millis)
    }

    override fun instant(): Instant = instant
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
}
