package com.example.autodroid.core.automotive

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.autodroid.core.demo.DemoScenarioStore
import com.example.autodroid.core.designsystem.AutoDroidTheme
import com.example.autodroid.core.designsystem.Brand
import com.example.autodroid.core.designsystem.CarDimens
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.core.navigation.NavigationManager
import com.example.autodroid.core.voice.VoiceState
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.data.repository.StreamingRadioRepository
import com.example.autodroid.domain.model.Gear
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.usecase.GetRadioStationsUseCase
import com.example.autodroid.domain.usecase.LimitBrowsingWhileDrivingUseCase
import com.example.autodroid.feature.dashboard.DriveScreen
import com.example.autodroid.feature.radio.RadioScreen
import com.example.autodroid.feature.radio.RadioUiState
import com.example.autodroid.feature.radio.RadioViewModel
import com.example.autodroid.feature.weather.domain.model.CountryPrefetchResult
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.RankedActivity
import com.example.autodroid.feature.weather.domain.model.ReasonKey
import com.example.autodroid.feature.weather.domain.model.RecommendedActivity
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.model.TopPick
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
import com.example.autodroid.feature.weather.ui.FetchStatus
import com.example.autodroid.feature.weather.ui.HomeContent
import com.example.autodroid.feature.weather.ui.SearchUiState
import com.example.autodroid.feature.weather.ui.WeatherMapGpsCoordinator
import com.example.autodroid.feature.weather.ui.WeatherSearchCoordinator
import com.example.autodroid.feature.weather.ui.WeatherSheetHeader
import com.example.autodroid.feature.weather.ui.WeatherUiState
import com.example.autodroid.feature.weather.ui.WeatherViewModel
import com.example.autodroid.testing.MainDispatcherRule
import com.example.autodroid.testing.TestTelemetryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * End-to-end AAOS driver-distraction / UX-restriction contracts across :app screens and ViewModels.
 * Verifies that moving / platform-restricted states clamp browsing lists and gate distracting
 * inputs and actions, and that returning to parked restores the full cockpit experience.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DrivingUxRestrictionContractTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

    @get:Rule
    val composeRule = createComposeRule()

    private val sortedCatalog = RadioStationCatalog.STATIONS.sortedBy { it.name }
    private val seattle = Location(
        id = 100L,
        name = "Seattle",
        latitude = 47.6062,
        longitude = -122.3321,
        country = "United States",
        admin1 = "Washington",
        countryCode = "US"
    )

    private fun fakeUxSource(flow: Flow<UxRestrictionsSnapshot?>): UxRestrictionsSource =
        object : UxRestrictionsSource {
            override fun observe(): Flow<UxRestrictionsSnapshot?> = flow
        }

    private fun sampleTopPicks(count: Int): List<TopPick> = List(count) { i ->
        TopPick(
            location = Location(
                id = i.toLong() + 1L,
                name = "PickCity$i",
                latitude = 40.0 + i,
                longitude = -70.0 - i,
                country = "Country",
                admin1 = null
            ),
            topActivity = RankedActivity(
                activity = RecommendedActivity.OUTDOOR_SIGHTSEEING,
                score = 80 - i,
                reasonKey = ReasonKey.OUTDOOR_MILD,
                reasonArgs = listOf(20)
            ),
            weatherCode = 0,
            maxTemp = 21.0
        )
    }

    private fun sampleHistory(count: Int): List<Location> = List(count) { i ->
        Location(
            id = 500L + i,
            name = "RecentCity$i",
            latitude = 35.0 + i,
            longitude = 10.0 + i,
            country = "Country",
            admin1 = null
        )
    }

    private fun createWeatherHarness(
        scope: TestScope,
        telemetry: TestTelemetryRepository,
        restrictionsFlow: MutableStateFlow<UxRestrictionsSnapshot?>,
        policy: UnknownSpeedPolicy = UnknownSpeedPolicy.TREAT_AS_PARKED,
        repository: WeatherRepository = mockk(relaxed = true),
        mapGpsCoordinator: WeatherMapGpsCoordinator = mockk(relaxed = true)
    ): WeatherViewModel {
        val getTopPicks = mockk<GetTopPicksUseCase>()
        val connectivityObserver = mockk<ConnectivityObserver>()
        val catalog = mockk<CountryCityCatalog>(relaxed = true)
        coEvery { getTopPicks(any(), any()) } returns emptyList()
        every { connectivityObserver.observe() } returns flowOf(ConnectivityStatus.Available)
        every { repository.observeRecentLocations(any()) } returns flowOf(emptyList())
        coEvery { repository.hasFreshForecast(any()) } returns false
        coEvery { repository.refreshForecast(any(), any()) } returns Result.Success(Unit)
        coEvery { repository.prefetchCountryCities(any(), any()) } returns
            CountryPrefetchResult(warmed = 0, remaining = 0)
        val rankedActivities = GetRankedActivitiesUseCase(
            setOf(SurfScorer(), SkiScorer(), OutdoorSightseeingScorer(), IndoorSightseeingScorer())
        )
        return WeatherViewModel(
            repository = repository,
            getRankedActivities = rankedActivities,
            getTopPicks = getTopPicks,
            connectivityObserver = connectivityObserver,
            searchCoordinator = WeatherSearchCoordinator(repository),
            mapGpsCoordinator = mapGpsCoordinator,
            countryCityCatalog = catalog,
            drivingStateManager = DrivingStateManager(
                telemetryRepository = telemetry,
                scope = scope.backgroundScope,
                unknownSpeedPolicy = policy,
                uxRestrictionsSource = fakeUxSource(restrictionsFlow)
            ),
            navigationManager = NavigationManager()
        )
    }

    @Test
    fun radioContract_drivingClampsViaDrivingStateManagerAndRestoresWhenParked() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(
                UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            )
            val scenarioStore = DemoScenarioStore()
            val manager = DrivingStateManager(
                telemetry,
                backgroundScope,
                UnknownSpeedPolicy.TREAT_AS_PARKED,
                fakeUxSource(restrictions)
            )
            val viewModel = RadioViewModel(
                getRadioStations = GetRadioStationsUseCase(StreamingRadioRepository(scenarioStore)),
                limitBrowsingWhileDriving = LimitBrowsingWhileDrivingUseCase(),
                demoScenarioSource = scenarioStore,
                nowPlayingStore = NowPlayingStore(),
                drivingStateManager = manager
            )
            val collector = backgroundScope.launch { viewModel.uiState.collect {} }

            composeRule.setContent {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                AutoDroidTheme {
                    RadioScreen(uiState = state, onRetry = {}, onStationClick = {})
                }
            }

            advanceUntilIdle()
            composeRule.waitForIdle()
            val parked = viewModel.uiState.value as RadioUiState.Success
            assertEquals(sortedCatalog.size, parked.stations.size)
            assertEquals(0, parked.hiddenCount)
            composeRule.onNodeWithText(sortedCatalog[0].name).assertIsDisplayed()
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(sortedCatalog.last().name))
            composeRule.onNodeWithText(sortedCatalog.last().name).assertIsDisplayed()
            assertEquals(
                0,
                composeRule.onAllNodesWithText("More stations available when parked")
                    .fetchSemanticsNodes().size
            )

            // Platform restriction forces driving mode even at 0 km/h and clamps to 2 items.
            restrictions.value = UxRestrictionsSnapshot(
                requiresDistractionOptimization = true,
                maxCumulativeContentItems = 2
            )
            advanceUntilIdle()
            composeRule.waitForIdle()
            val cappedByPlatform = viewModel.uiState.value as RadioUiState.Success
            assertEquals(2, cappedByPlatform.stations.size)
            assertEquals(sortedCatalog.size - 2, cappedByPlatform.hiddenCount)
            composeRule.onNodeWithText(sortedCatalog[0].name).assertIsDisplayed()
            composeRule.onNodeWithText(sortedCatalog[1].name).assertIsDisplayed()
            assertEquals(
                0,
                composeRule.onAllNodesWithText(sortedCatalog[2].name).fetchSemanticsNodes().size
            )
            composeRule.onNodeWithText("More stations available when parked").assertIsDisplayed()
            composeRule.onNodeWithText("${sortedCatalog.size - 2} hidden").assertIsDisplayed()

            // Speed > 5 km/h with unlimited platform cap falls back to default cap (4).
            restrictions.value = UxRestrictionsSnapshot(
                requiresDistractionOptimization = false,
                maxCumulativeContentItems = UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS
            )
            telemetry.emit(VehicleState(speedKmh = 55f))
            advanceUntilIdle()
            composeRule.waitForIdle()
            val defaultCap = LimitBrowsingWhileDrivingUseCase.MAX_ITEMS_WHILE_DRIVING
            val cappedBySpeed = viewModel.uiState.value as RadioUiState.Success
            assertEquals(defaultCap, cappedBySpeed.stations.size)
            assertEquals(sortedCatalog.size - defaultCap, cappedBySpeed.hiddenCount)
            composeRule.onNodeWithText("${sortedCatalog.size - defaultCap} hidden").assertIsDisplayed()

            // Returning to parked restores the full catalog and clears the restriction footer.
            telemetry.emit(VehicleState(speedKmh = 0f))
            advanceUntilIdle()
            composeRule.waitForIdle()
            val restored = viewModel.uiState.value as RadioUiState.Success
            assertEquals(sortedCatalog.size, restored.stations.size)
            assertEquals(0, restored.hiddenCount)
            composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(sortedCatalog.last().name))
            composeRule.onNodeWithText(sortedCatalog.last().name).assertIsDisplayed()
            assertEquals(
                0,
                composeRule.onAllNodesWithText("More stations available when parked")
                    .fetchSemanticsNodes().size
            )
            collector.cancel()
        }

    @Test
    fun radioContract_failClosedOnUnknownSpeedClampsList() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState.NO_DATA)
            val scenarioStore = DemoScenarioStore()
            val manager = DrivingStateManager(
                telemetry,
                backgroundScope,
                UnknownSpeedPolicy.TREAT_AS_DRIVING,
                fakeUxSource(MutableStateFlow(null))
            )
            val viewModel = RadioViewModel(
                getRadioStations = GetRadioStationsUseCase(StreamingRadioRepository(scenarioStore)),
                limitBrowsingWhileDriving = LimitBrowsingWhileDrivingUseCase(),
                demoScenarioSource = scenarioStore,
                nowPlayingStore = NowPlayingStore(),
                drivingStateManager = manager
            )
            val collector = backgroundScope.launch { viewModel.uiState.collect {} }

            composeRule.setContent {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                AutoDroidTheme {
                    RadioScreen(uiState = state, onRetry = {}, onStationClick = {})
                }
            }

            advanceUntilIdle()
            composeRule.waitForIdle()
            val defaultCap = LimitBrowsingWhileDrivingUseCase.MAX_ITEMS_WHILE_DRIVING
            val state = viewModel.uiState.value as RadioUiState.Success
            assertEquals(defaultCap, state.stations.size)
            assertEquals(sortedCatalog.size - defaultCap, state.hiddenCount)
            composeRule.onNodeWithText("More stations available when parked").assertIsDisplayed()
            collector.cancel()
        }

    @Test
    fun driveContract_focusModeHidesSecondaryTelemetryAndRestoresWhenParked() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f, fuelLevelPercent = 80f, gear = Gear.Park))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(
                UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            )
            val manager = DrivingStateManager(
                telemetry,
                backgroundScope,
                UnknownSpeedPolicy.TREAT_AS_DRIVING,
                fakeUxSource(restrictions)
            )
            val collector = backgroundScope.launch { manager.isDriving.collect {} }
            advanceUntilIdle()

            composeRule.setContent {
                val isDriving by manager.isDriving.collectAsStateWithLifecycle()
                val vehicleState by telemetry.vehicleState.collectAsStateWithLifecycle()
                AutoDroidTheme(brand = Brand.NORTHWIND, darkTheme = true, focusMode = isDriving) {
                    DriveScreen(
                        vehicleState = vehicleState,
                        isDriving = isDriving,
                        voiceState = VoiceState.IDLE,
                        transcript = "",
                        nowPlaying = RadioStationCatalog.STATIONS.first(),
                        onVoiceCommand = {},
                        onVoiceCommandLong = {},
                        onPreviousStation = {},
                        onNextStation = {}
                    )
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithText("Parked").assertIsDisplayed()
            composeRule.onNodeWithText("Energy").assertIsDisplayed()
            composeRule.onNodeWithText("80%").assertIsDisplayed()

            // Platform restriction forces focus mode at 0 km/h and hides Energy tile.
            restrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = true)
            advanceUntilIdle()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Driving · focus").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithText("Energy").fetchSemanticsNodes().size)
            composeRule.onNodeWithContentDescription(
                "Voice assistant, idle. Long press for navigation"
            ).assertIsDisplayed()

            // Lifting platform restriction restores Parked telemetry.
            restrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            advanceUntilIdle()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Parked").assertIsDisplayed()
            composeRule.onNodeWithText("Energy").assertIsDisplayed()
            collector.cancel()
        }

    @Test
    fun weatherHomeContract_drivingClampsTopPicksAndRecentsAndRespectsPlatformCap() {
        val picks = sampleTopPicks(6)
        val history = sampleHistory(6)
        val searchHits = listOf(
            Location(id = 900L, name = "SearchResultCity", latitude = 0.0, longitude = 0.0, country = "Test", admin1 = null)
        )
        var uiState by mutableStateOf(
            WeatherUiState(
                topPicks = picks,
                topPicksFetch = FetchStatus.Idle,
                recentHistory = history,
                search = SearchUiState.Results(searchHits),
                isDriving = false
            )
        )

        composeRule.setContent {
            AutoDroidTheme {
                HomeContent(
                    uiState = uiState,
                    onLocationSelected = {},
                    onRefresh = {}
                )
            }
        }

        // Parked shows search results and does not cap top picks.
        composeRule.onNodeWithText("SearchResultCity", substring = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("PickCity0").fetchSemanticsNodes().size)

        // Driving without explicit platform cap hides search results and caps top picks to 4.
        composeRule.runOnIdle {
            uiState = uiState.copy(
                isDriving = true,
                maxCumulativeContentItems = UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS
            )
        }
        assertEquals(
            0,
            composeRule.onAllNodesWithText("SearchResultCity", substring = true).fetchSemanticsNodes().size
        )
        composeRule.onNodeWithText("PickCity0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PickCity3").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("PickCity4").fetchSemanticsNodes().size)

        // Recent tab is also capped to 4 while driving with unlimited platform cap.
        composeRule.onNodeWithText("Recent").performScrollTo().performClick()
        composeRule.onNodeWithText("RecentCity0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RecentCity3").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("RecentCity4").fetchSemanticsNodes().size)

        // Stricter platform maxCumulativeContentItems = 2 clamps both Recent and Top Picks.
        composeRule.runOnIdle {
            uiState = uiState.copy(maxCumulativeContentItems = 2)
        }
        composeRule.onNodeWithText("RecentCity0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RecentCity1").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("RecentCity2").fetchSemanticsNodes().size)

        composeRule.onNodeWithText("Top Picks").performScrollTo().performClick()
        composeRule.onNodeWithText("PickCity0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PickCity1").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("PickCity2").fetchSemanticsNodes().size)

        // Platform cap = 0 hides all browsable cards and the Recent tab.
        composeRule.runOnIdle {
            uiState = uiState.copy(maxCumulativeContentItems = 0)
        }
        assertEquals(0, composeRule.onAllNodesWithText("PickCity0").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Recent").fetchSemanticsNodes().size)

        // Returning to parked restores search results and full list cap.
        composeRule.runOnIdle {
            uiState = uiState.copy(
                isDriving = false,
                maxCumulativeContentItems = UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS
            )
        }
        composeRule.onNodeWithText("SearchResultCity", substring = true).assertIsDisplayed()
    }

    @Test
    fun weatherHeaderContract_detailHidesShareAndWikipediaWhileDrivingAndRestoresWhenParked() {
        var isDriving by mutableStateOf(false)

        composeRule.setContent {
            AutoDroidTheme {
                WeatherSheetHeader(
                    title = "Seattle",
                    inDetail = true,
                    canShare = !isDriving,
                    shareInProgress = false,
                    sheetFullyExpanded = false,
                    isDriving = isDriving,
                    onBack = {},
                    onShare = {},
                    wikipediaUrl = if (isDriving) null else "https://en.wikipedia.org/wiki/Seattle"
                )
            }
        }

        composeRule.onNodeWithContentDescription("Open Wikipedia").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Share weather").assertIsDisplayed()

        composeRule.runOnIdle { isDriving = true }
        assertEquals(
            0,
            composeRule.onAllNodesWithContentDescription("Open Wikipedia").fetchSemanticsNodes().size
        )
        assertEquals(
            0,
            composeRule.onAllNodesWithContentDescription("Share weather").fetchSemanticsNodes().size
        )
        composeRule.onNodeWithContentDescription("Back")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(CarDimens.Compact.touchTarget)

        composeRule.runOnIdle { isDriving = false }
        composeRule.onNodeWithContentDescription("Open Wikipedia").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Share weather").assertIsDisplayed()
    }

    @Test
    fun weatherViewModelContract_drivingBlocksSearchQueriesEvenWithoutNoKeyboardFlag() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 60f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(null)
            val repository = mockk<WeatherRepository>(relaxed = true)
            coEvery { repository.searchCity(any()) } returns Result.Success(emptyList())
            val viewModel = createWeatherHarness(this, telemetry, restrictions, repository = repository)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.isDriving)
            assertFalse(viewModel.uiState.value.noKeyboard)
            assertFalse(viewModel.uiState.value.isSearchInputEnabled)

            viewModel.onQueryChanged("Seattle")
            advanceUntilIdle()
            assertEquals("", viewModel.uiState.value.query)
            coVerify(exactly = 0) { repository.searchCity(any()) }

            telemetry.emit(VehicleState(speedKmh = 0f))
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isDriving)
            assertTrue(viewModel.uiState.value.isSearchInputEnabled)

            viewModel.onQueryChanged("Seattle")
            advanceUntilIdle()
            assertEquals("Seattle", viewModel.uiState.value.query)
            coVerify(exactly = 1) { repository.searchCity("Seattle") }
        }

    @Test
    fun weatherViewModelContract_drivingBlocksShareAndCancelsInFlightShare() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(
                UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            )
            val repository = mockk<WeatherRepository>(relaxed = true)
            val day = DailyForecast("2026-12-31", 1, 12.0, 6.0, 0.0, 0.0, 8.0, null)
            every { repository.getForecastFlow(seattle) } returns flowOf(WeatherForecast(seattle, listOf(day)))

            val viewModel = createWeatherHarness(this, telemetry, restrictions, repository = repository)
            viewModel.onLocationSelected(seattle)
            advanceUntilIdle()

            // Parked: share starts normally.
            viewModel.onShareRequested()
            runCurrent()
            assertTrue(viewModel.uiState.value.shareInProgress)

            // Platform enters driving restriction: in-flight share is cancelled.
            restrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = true)
            runCurrent()
            assertFalse(viewModel.uiState.value.shareInProgress)

            // Attempting to start a new share while driving is rejected.
            viewModel.onShareRequested()
            runCurrent()
            assertFalse(viewModel.uiState.value.shareInProgress)

            // Parked again: share works normally.
            restrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            runCurrent()
            viewModel.onShareRequested()
            runCurrent()
            assertTrue(viewModel.uiState.value.shareInProgress)
        }

    @Test
    fun weatherViewModelContract_propagatesMaxCumulativeContentItemsAndResetsOnNull() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(null)
            val viewModel = createWeatherHarness(this, telemetry, restrictions)
            advanceUntilIdle()

            assertEquals(Int.MAX_VALUE, viewModel.uiState.value.maxBrowsingItems)

            restrictions.value = UxRestrictionsSnapshot(
                requiresDistractionOptimization = true,
                maxCumulativeContentItems = 2
            )
            advanceUntilIdle()
            assertEquals(2, viewModel.uiState.value.maxBrowsingItems)

            // Platform gap while moving falls back to MAX_ITEMS_WHILE_DRIVING (4).
            telemetry.emit(VehicleState(speedKmh = 60f))
            restrictions.value = null
            advanceUntilIdle()
            assertEquals(
                LimitBrowsingWhileDrivingUseCase.MAX_ITEMS_WHILE_DRIVING,
                viewModel.uiState.value.maxBrowsingItems
            )

            // Returning to parked restores unlimited browsing.
            telemetry.emit(VehicleState(speedKmh = 0f))
            advanceUntilIdle()
            assertEquals(Int.MAX_VALUE, viewModel.uiState.value.maxBrowsingItems)
        }

    @Test
    fun weatherViewModelContract_platformRestrictionAtZeroSpeedBlocksMapTapsUntilParked() =
        runTest(mainDispatcherRule.dispatcher) {
            val telemetry = TestTelemetryRepository(VehicleState(speedKmh = 0f))
            val restrictions = MutableStateFlow<UxRestrictionsSnapshot?>(
                UxRestrictionsSnapshot(requiresDistractionOptimization = true)
            )
            val mapGpsCoordinator = mockk<WeatherMapGpsCoordinator>(relaxed = true)
            val viewModel = createWeatherHarness(
                this,
                telemetry,
                restrictions,
                mapGpsCoordinator = mapGpsCoordinator
            )
            advanceUntilIdle()

            viewModel.onMapTapped(47.6, -122.3)
            advanceUntilIdle()
            coVerify(exactly = 0) { mapGpsCoordinator.resolveMapTap(any(), any(), any()) }

            restrictions.value = UxRestrictionsSnapshot(requiresDistractionOptimization = false)
            advanceUntilIdle()
            viewModel.onMapTapped(47.6, -122.3)
            advanceUntilIdle()
            coVerify(exactly = 1) { mapGpsCoordinator.resolveMapTap(47.6, -122.3, any()) }
        }
}
