package com.example.autodroid.feature.weather.ui

import com.example.autodroid.feature.weather.domain.model.CountryPrefetchResult
import com.example.autodroid.feature.weather.domain.repository.WeatherRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WeatherCountryWarmerTest {

    private val repository = mockk<WeatherRepository>(relaxed = true)

    @Test
    fun `addCountryWarmBudget triggers prefetch`() = runTest {
        val warmer = WeatherCountryWarmer(repository, backgroundScope)

        warmer.addCountryWarmBudget("GB", 2)

        advanceTimeBy(1000)
        coVerify(exactly = 1) { repository.prefetchCountryCities("GB", 2) }
    }

    @Test
    fun `failed pass releases its budget instead of losing it`() = runTest {
        coEvery { repository.prefetchCountryCities("GB", 3) } throws IOException("boom")
        val warmer = WeatherCountryWarmer(repository, backgroundScope)

        warmer.addCountryWarmBudget("GB", 3)
        runCurrent()

        assertEquals(3, warmer.pendingBudget)
    }

    @Test
    fun `cancelled pass releases its budget to the same country`() = runTest {
        coEvery { repository.prefetchCountryCities("GB", 4) } coAnswers { awaitCancellation() }
        val warmer = WeatherCountryWarmer(repository, backgroundScope)

        warmer.addCountryWarmBudget("GB", 4)
        runCurrent()
        assertEquals(0, warmer.pendingBudget) // taken by the in-flight pass

        backgroundScope.coroutineContext[kotlinx.coroutines.Job]!!.children.forEach { it.cancel() }
        runCurrent()

        assertEquals(4, warmer.pendingBudget)
    }

    @Test
    fun `switching country does not leak the old budget into the new one`() = runTest {
        coEvery { repository.prefetchCountryCities("GB", 5) } coAnswers { awaitCancellation() }
        coEvery { repository.prefetchCountryCities("FR", any()) } returns
            CountryPrefetchResult(warmed = 2, remaining = 0)
        val warmer = WeatherCountryWarmer(repository, backgroundScope)

        warmer.addCountryWarmBudget("GB", 5)
        runCurrent()
        warmer.addCountryWarmBudget("FR", 2)
        runCurrent()

        coVerify(exactly = 1) { repository.prefetchCountryCities("FR", 2) }
        coVerify(exactly = 0) { repository.prefetchCountryCities("FR", 7) }
        assertEquals(0, warmer.pendingBudget)
    }
}
