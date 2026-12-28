package com.example.autodroid.feature.weather.ui

import com.example.autodroid.core.automotive.DrivingStateManager
import com.example.autodroid.core.automotive.UxRestrictionsSnapshot
import com.example.autodroid.core.navigation.NavigationManager
import com.example.autodroid.feature.weather.domain.model.AppError
import com.example.autodroid.feature.weather.domain.model.CountryPrefetchResult
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.RecommendedActivity
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.model.WeatherForecast
import com.example.autodroid.feature.weather.domain.repository.WeatherRepository
import com.example.autodroid.feature.weather.domain.usecase.CountryCityCatalog
import com.example.autodroid.feature.weather.domain.usecase.GetRankedActivitiesUseCase
import com.example.autodroid.feature.weather.domain.usecase.GetTopPicksUseCase
import com.example.autodroid.feature.weather.domain.usecase.scorer.IndoorSightseeingScorer
import com.example.autodroid.feature.weather.domain.usecase.scorer.OutdoorSightseeingScorer
import com.example.autodroid.feature.weather.domain.usecase.scorer.SkiScorer
import com.example.autodroid.feature.weather.domain.usecase.scorer.SurfScorer
import com.example.autodroid.feature.weather.domain.util.ConnectivityObserver
import com.example.autodroid.feature.weather.domain.util.ConnectivityStatus
import com.example.autodroid.feature.weather.ui.util.UiText
import com.example.autodroid.feature.weather.ui.util.asUiText
import com.example.autodroid.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class WeatherViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val repository = mockk<WeatherRepository>(relaxed = true)
    private val getTopPicks = mockk<GetTopPicksUseCase>()
    private val connectivityObserver = mockk<ConnectivityObserver>()
    private val mapGpsCoordinator = mockk<WeatherMapGpsCoordinator>(relaxed = true)
    private val catalog = mockk<CountryCityCatalog>(relaxed = true)
    private val drivingStateManager = mockk<DrivingStateManager>()
    private val isDriving = MutableStateFlow(false)
    private val uxRestrictions = MutableStateFlow(UxRestrictionsSnapshot(requiresDistractionOptimization = false))
    private val rankedActivities = GetRankedActivitiesUseCase(
        setOf(SurfScorer(), SkiScorer(), OutdoorSightseeingScorer(), IndoorSightseeingScorer())
    )

    private val lisbon = Location(
        id = 1,
        name = "Lisbon",
        latitude = 38.72,
        longitude = -9.14,
        country = "Portugal",
        admin1 = null,
        hasSeaAccess = true,
        countryCode = "PT"
    )

    private fun createViewModel(): WeatherViewModel {
        coEvery { getTopPicks(any(), any()) } returns emptyList()
        every { connectivityObserver.observe() } returns flowOf(ConnectivityStatus.Available)
        every { drivingStateManager.isDriving } returns isDriving
        every { drivingStateManager.uxRestrictions } returns uxRestrictions
        every { repository.observeRecentLocations(any()) } returns flowOf(emptyList())
        coEvery { repository.hasFreshForecast(any()) } returns false
        coEvery { repository.refreshForecast(any(), any()) } returns Result.Success(Unit)
        coEvery { repository.prefetchCountryCities(any(), any()) } returns
            CountryPrefetchResult(warmed = 0, remaining = 0)
        return WeatherViewModel(
            repository = repository,
            getRankedActivities = rankedActivities,
            getTopPicks = getTopPicks,
            connectivityObserver = connectivityObserver,
            searchCoordinator = WeatherSearchCoordinator(repository),
            mapGpsCoordinator = mapGpsCoordinator,
            countryCityCatalog = catalog,
            drivingStateManager = drivingStateManager,
            navigationManager = NavigationManager()
        )
    }

    private fun city(id: Long, name: String) = Location(id, name, 0.0, 0.0, "X", null)

    // region search staleness

    @Test
    fun `slow search for an earlier query never overwrites the newer query`() = runTest {
        coEvery { repository.searchCity("Lon") } coAnswers {
            delay(2_000)
            Result.Success(listOf(city(1, "London")))
        }
        coEvery { repository.searchCity("Paris") } returns Result.Success(listOf(city(2, "Paris")))
        val viewModel = createViewModel()

        viewModel.onQueryChanged("Lon")
        advanceTimeBy(600) // debounce passed, London search in flight
        viewModel.onQueryChanged("Paris")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("Paris", state.query)
        assertEquals(listOf("Paris"), state.searchResults.map { it.name })
    }

    @Test
    fun `shortening the query cancels the in-flight search and stays idle`() = runTest {
        coEvery { repository.searchCity("Lon") } coAnswers {
            delay(2_000)
            Result.Success(listOf(city(1, "London")))
        }
        val viewModel = createViewModel()

        viewModel.onQueryChanged("Lon")
        advanceTimeBy(600)
        viewModel.onQueryChanged("Lo")
        advanceUntilIdle()

        assertEquals(SearchUiState.Idle, viewModel.uiState.value.search)
    }

    @Test
    fun `noKeyboard disables search input and rejects non-empty queries`() = runTest {
        val viewModel = createViewModel()
        uxRestrictions.value = UxRestrictionsSnapshot(
            requiresDistractionOptimization = true,
            noKeyboard = true
        )
        runCurrent()

        assertTrue(viewModel.uiState.value.noKeyboard)
        assertFalse(viewModel.uiState.value.isSearchInputEnabled)

        viewModel.onQueryChanged("Paris")
        advanceUntilIdle()
        assertEquals("", viewModel.uiState.value.query)

        uxRestrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = false, noKeyboard = false)
        runCurrent()
        assertFalse(viewModel.uiState.value.noKeyboard)
        assertTrue(viewModel.uiState.value.isSearchInputEnabled)
    }

    @Test
    fun `results arriving after a city was picked are dropped`() = runTest {
        coEvery { repository.searchCity("Lisbon") } coAnswers {
            delay(2_000)
            Result.Success(listOf(lisbon))
        }
        every { repository.getForecastFlow(any()) } returns flowOf(null)
        val viewModel = createViewModel()

        viewModel.onQueryChanged("Lisbon")
        advanceTimeBy(600)
        viewModel.onLocationSelected(lisbon)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("", state.query)
        assertEquals(SearchUiState.Idle, state.search)
    }

    @Test
    fun `retyping the same query after clearing it searches again`() = runTest {
        coEvery { repository.searchCity("Paris") } returns Result.Success(listOf(city(2, "Paris")))
        val viewModel = createViewModel()

        viewModel.onQueryChanged("Paris")
        advanceUntilIdle()
        viewModel.onQueryChanged("Pa")
        viewModel.onQueryChanged("Paris") // within the debounce window
        advanceUntilIdle()

        assertEquals(listOf("Paris"), viewModel.uiState.value.searchResults.map { it.name })
        coVerify(exactly = 2) { repository.searchCity("Paris") }
    }

    // endregion

    // region null / unknown rendering

    @Test
    fun `unknown wave height hides surfing instead of showing zero`() = runTest {
        val day = DailyForecast(
            date = "2026-12-06",
            weatherCode = 1,
            maxTemp = 24.0,
            minTemp = 16.0,
            precipitationSum = 0.0,
            snowfallSum = 0.0,
            maxWindSpeed = 10.0,
            waveHeightMax = null
        )
        every { repository.getForecastFlow(lisbon) } returns flowOf(WeatherForecast(lisbon, listOf(day)))
        val viewModel = createViewModel()

        viewModel.onLocationSelected(lisbon)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.forecast)
        assertTrue(state.rankedActivities.isNotEmpty())
        assertTrue(state.rankedActivities.none { it.activity == RecommendedActivity.SURFING })
        assertEquals(FetchStatus.Idle, state.forecastFetch)
    }

    @Test
    fun `forecast without days settles loading and cannot be shared`() = runTest {
        every { repository.getForecastFlow(lisbon) } returns flowOf(WeatherForecast(lisbon, emptyList()))
        val viewModel = createViewModel()

        viewModel.onLocationSelected(lisbon)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(WeatherDestination.Detail(lisbon), state.destination)
        assertTrue(state.rankedActivities.isEmpty())
        assertFalse(state.canShare)
        assertFalse(state.isLoadingForecast)

        viewModel.onShareRequested()
        assertFalse(viewModel.uiState.value.shareInProgress)
    }

    @Test
    fun `equal resource errors are equal so state does not re-emit`() {
        val first = AppError.NetworkError.NoConnectivity.asUiText()
        val second = AppError.NetworkError.NoConnectivity.asUiText()
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertEquals(
            UiText.StringResource(7, 1, "a"),
            UiText.StringResource(7, 1, "a")
        )
        assertFalse(UiText.StringResource(7, 1) == UiText.StringResource(7, 2))
        assertEquals(
            FetchStatus.Failed(first),
            FetchStatus.Failed(second)
        )
    }

    // endregion

    // region share

    private fun stubSharableForecast() {
        val day = DailyForecast("2026-12-06", 1, 20.0, 12.0, 0.0, 0.0, 5.0, 1.2)
        every { repository.getForecastFlow(lisbon) } returns flowOf(WeatherForecast(lisbon, listOf(day)))
    }

    @Test
    fun `share resets and reports failure when the capture never finishes`() = runTest {
        stubSharableForecast()
        val viewModel = createViewModel()
        val outcomes = mutableListOf<ShareWeatherOutcome>()
        backgroundScope.launch { viewModel.shareOutcomes.collect { outcomes += it } }
        viewModel.onLocationSelected(lisbon)
        advanceUntilIdle()

        viewModel.onShareRequested()
        runCurrent()
        assertTrue(viewModel.uiState.value.shareInProgress)

        advanceTimeBy(15_001)
        runCurrent()

        assertFalse(viewModel.uiState.value.shareInProgress)
        assertEquals(listOf(ShareWeatherOutcome(shared = false)), outcomes)

        // A capture that reports late is ignored rather than re-toggling anything.
        viewModel.onShareFinished(ShareWeatherOutcome(shared = true))
        runCurrent()
        assertEquals(1, outcomes.size)
    }

    @Test
    fun `finished share resets the flag and cancels the watchdog`() = runTest {
        stubSharableForecast()
        val viewModel = createViewModel()
        val outcomes = mutableListOf<ShareWeatherOutcome>()
        backgroundScope.launch { viewModel.shareOutcomes.collect { outcomes += it } }
        viewModel.onLocationSelected(lisbon)
        advanceUntilIdle()

        viewModel.onShareRequested()
        viewModel.onShareFinished(ShareWeatherOutcome(shared = true, savedToDownloads = true))
        advanceTimeBy(30_000)
        runCurrent()

        assertFalse(viewModel.uiState.value.shareInProgress)
        assertEquals(listOf(ShareWeatherOutcome(shared = true, savedToDownloads = true)), outcomes)
    }

    @Test
    fun `leaving detail resets a pending share`() = runTest {
        stubSharableForecast()
        val viewModel = createViewModel()
        viewModel.onLocationSelected(lisbon)
        advanceUntilIdle()

        viewModel.onShareRequested()
        viewModel.onBack()

        assertFalse(viewModel.uiState.value.shareInProgress)
    }

    // endregion

    // region warmer budget

    @Test
    fun `warmer budget taken by a failing pass is released for the next one`() = runTest {
        every { catalog.isoForCountryName(any()) } returns null
        coEvery { mapGpsCoordinator.resolveDeviceLocation(any()) } returns lisbon
        val viewModel = createViewModel()
        coEvery { repository.prefetchCountryCities("PT", 8) } throws IOException("offline")
        coEvery { repository.prefetchCountryCities("PT", 16) } returns
            CountryPrefetchResult(warmed = 16, remaining = 0)

        viewModel.onLocationPermissionResult(true)
        advanceUntilIdle()
        viewModel.onLocationPermissionResult(true)
        advanceUntilIdle()

        coVerifyOrder {
            repository.prefetchCountryCities("PT", 8)
            repository.prefetchCountryCities("PT", 16)
        }
    }

    // endregion

    // region driving

    @Test
    fun `map taps are ignored while driving`() = runTest {
        val viewModel = createViewModel()
        isDriving.value = true
        advanceUntilIdle()

        viewModel.onMapTapped(1.0, 2.0)
        advanceUntilIdle()

        assertEquals(FetchStatus.Idle, viewModel.uiState.value.mapTapFetch)
        coVerify(exactly = 0) { mapGpsCoordinator.resolveMapTap(any(), any(), any()) }
        assertNull(viewModel.uiState.value.selectedLocation)
    }

    // endregion
}
