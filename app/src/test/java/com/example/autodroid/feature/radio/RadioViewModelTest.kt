package com.example.autodroid.feature.radio

import com.example.autodroid.core.automotive.DrivingStateManager
import com.example.autodroid.core.automotive.UnknownSpeedPolicy
import com.example.autodroid.core.automotive.UxRestrictionsSnapshot
import com.example.autodroid.core.automotive.UxRestrictionsSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.autodroid.core.demo.DemoScenario
import com.example.autodroid.core.demo.DemoScenarioStore
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.data.repository.StreamingRadioRepository
import com.example.autodroid.domain.model.VehicleState
import com.example.autodroid.domain.usecase.GetRadioStationsUseCase
import com.example.autodroid.domain.usecase.LimitBrowsingWhileDrivingUseCase
import com.example.autodroid.testing.MainDispatcherRule
import com.example.autodroid.testing.TestTelemetryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import java.io.IOException
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.repository.RadioRepository
import kotlinx.coroutines.delay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RadioViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val scenarioStore = DemoScenarioStore()
    private val nowPlayingStore = NowPlayingStore()
    private val telemetry = TestTelemetryRepository()
    private val restrictionsFlow = MutableStateFlow<UxRestrictionsSnapshot?>(null)
    private val uxRestrictionsSource = object : UxRestrictionsSource {
        override fun observe(): Flow<UxRestrictionsSnapshot?> = restrictionsFlow
    }

    private fun TestScope.createViewModel(): RadioViewModel {
        val viewModel = RadioViewModel(
            getRadioStations = GetRadioStationsUseCase(SlowRepository(StreamingRadioRepository(scenarioStore))),
            limitBrowsingWhileDriving = LimitBrowsingWhileDrivingUseCase(),
            demoScenarioSource = scenarioStore,
            nowPlayingStore = nowPlayingStore,
            drivingStateManager = DrivingStateManager(
                telemetry,
                backgroundScope,
                UnknownSpeedPolicy.TREAT_AS_PARKED,
                uxRestrictionsSource
            )
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        return viewModel
    }

    @Test
    fun `starts in loading`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()

        assertEquals(RadioUiState.Loading, viewModel.uiState.value)
    }

    @Test
    fun `parked shows every station sorted by name`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value as RadioUiState.Success
        assertEquals(RadioStationCatalog.STATIONS.size, state.stations.size)
        assertEquals(RadioStationCatalog.STATIONS.map { it.name }.sorted(), state.stations.map { it.name })
        assertEquals(0, state.hiddenCount)
    }

    @Test
    fun `driving limits the list and recovers when parked`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        telemetry.emit(VehicleState(speedKmh = 50f))
        val driving = viewModel.uiState.value as RadioUiState.Success
        assertEquals(LimitBrowsingWhileDrivingUseCase.MAX_ITEMS_WHILE_DRIVING, driving.stations.size)
        assertTrue(driving.hiddenCount > 0)

        telemetry.emit(VehicleState(speedKmh = 0f))
        val parked = viewModel.uiState.value as RadioUiState.Success
        assertEquals(0, parked.hiddenCount)
    }

    @Test
    fun `platform maxCumulativeContentItems caps stations when restricted`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        restrictionsFlow.value = UxRestrictionsSnapshot(
            requiresDistractionOptimization = true,
            maxCumulativeContentItems = 2
        )
        advanceUntilIdle()

        val restricted = viewModel.uiState.value as RadioUiState.Success
        assertEquals(2, restricted.stations.size)
        assertEquals(RadioStationCatalog.STATIONS.size - 2, restricted.hiddenCount)

        restrictionsFlow.value = UxRestrictionsSnapshot(requiresDistractionOptimization = false)
        advanceUntilIdle()

        val unrestricted = viewModel.uiState.value as RadioUiState.Success
        assertEquals(RadioStationCatalog.STATIONS.size, unrestricted.stations.size)
        assertEquals(0, unrestricted.hiddenCount)
    }

    @Test
    fun `empty directory shows empty state`() = runTest(mainDispatcherRule.dispatcher) {
        scenarioStore.select(DemoScenario.EMPTY)
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(RadioUiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun `failure shows error and retry recovers`() = runTest(mainDispatcherRule.dispatcher) {
        scenarioStore.select(DemoScenario.ERROR)
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value is RadioUiState.Error)

        viewModel.selectDemoScenario(DemoScenario.NORMAL)
        assertEquals(RadioUiState.Loading, viewModel.uiState.value)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is RadioUiState.Success)
    }

    @Test
    fun `error state shows a user facing message not the raw exception`() = runTest(mainDispatcherRule.dispatcher) {
        scenarioStore.select(DemoScenario.ERROR)
        val viewModel = createViewModel()
        advanceUntilIdle()

        val message = (viewModel.uiState.value as RadioUiState.Error).message
        assertEquals(IOException("x").toRadioUserMessage(), message)
        assertFalse(message.contains("station directory"))
    }

    @Test
    fun `unexpected exception maps to generic message`() {
        val message = IllegalStateException("java.lang.NullPointerException at Foo.kt:12").toRadioUserMessage()

        assertFalse(message.contains("NullPointerException"))
        assertTrue(message.isNotBlank())
    }

    @Test
    fun `loaded stations are pushed into the now playing store`() = runTest(mainDispatcherRule.dispatcher) {
        createViewModel()
        advanceUntilIdle()

        assertEquals(RadioStationCatalog.STATIONS.sortedBy { it.name }, nowPlayingStore.stations.value)
        assertEquals(nowPlayingStore.stations.value.first(), nowPlayingStore.station.value)
    }
}

/** Adds the latency a real directory lookup would have so Loading is observable. */
private class SlowRepository(private val delegate: RadioRepository) : RadioRepository {
    override suspend fun getStations(): Result<List<RadioStation>> {
        delay(800)
        return delegate.getStations()
    }

    override suspend fun getStation(id: String): Result<RadioStation?> = delegate.getStation(id)
}
