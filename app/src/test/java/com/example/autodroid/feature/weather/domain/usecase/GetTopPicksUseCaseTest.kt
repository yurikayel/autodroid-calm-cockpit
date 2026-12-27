package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.AppError
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.model.WeatherForecast
import com.example.autodroid.feature.weather.domain.repository.WeatherRepository
import com.example.autodroid.feature.weather.domain.usecase.scorer.OutdoorSightseeingScorer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GetTopPicksUseCaseTest {

    private val repo = mockk<WeatherRepository>()
    private val cache = TopPicksCache()
    private val useCase = GetTopPicksUseCase(
        repo,
        GetRankedActivitiesUseCase(setOf(OutdoorSightseeingScorer())),
        FeaturedCities(),
        cache
    )

    private fun ok(location: Location) = Result.Success(
        WeatherForecast(location, listOf(DailyForecast("2026-01-01", 1, 20.0, 15.0, 0.0, 0.0, 5.0)))
    )

    @Test
    fun `different counts do not share cache entries`() = runTest {
        coEvery { repo.getForecastRemote(any()) } answers { ok(firstArg()) }
        assertEquals(2, useCase(count = 2).size)
        assertEquals(4, useCase(count = 4).size)
    }

    @Test
    fun `same count is served from cache`() = runTest {
        coEvery { repo.getForecastRemote(any()) } answers { ok(firstArg()) }
        useCase(count = 2)
        useCase(count = 2)
        coVerify(exactly = 2) { repo.getForecastRemote(any()) }
    }

    @Test
    fun `total failure is not cached`() = runTest {
        coEvery { repo.getForecastRemote(any()) } returns Result.Error(AppError.NetworkError.NoConnectivity)
        assertTrue(useCase(count = 2).isEmpty())
        coEvery { repo.getForecastRemote(any()) } answers { ok(firstArg()) }
        assertEquals(2, useCase(count = 2).size)
    }
}
