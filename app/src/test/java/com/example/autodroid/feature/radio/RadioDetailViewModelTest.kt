package com.example.autodroid.feature.radio

import com.example.autodroid.core.demo.DemoScenario
import com.example.autodroid.core.demo.DemoScenarioStore
import com.example.autodroid.core.media.NowPlayingStore
import com.example.autodroid.core.media.PlaybackState
import com.example.autodroid.core.media.RadioPlayer
import com.example.autodroid.data.repository.RadioStationCatalog
import com.example.autodroid.data.repository.StreamingRadioRepository
import com.example.autodroid.domain.usecase.GetStationByIdUseCase
import com.example.autodroid.testing.MainDispatcherRule
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RadioDetailViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val scenarioStore = DemoScenarioStore()
    private val nowPlayingStore = NowPlayingStore()
    private val player: RadioPlayer = mockk(relaxed = true)

    @Before
    fun setUp() {
        nowPlayingStore.setStations(RadioStationCatalog.STATIONS)
    }

    private fun createViewModel(id: String) = RadioDetailViewModel(
        id,
        GetStationByIdUseCase(StreamingRadioRepository(scenarioStore)),
        nowPlayingStore,
        player
    )

    @Test
    fun `known id shows the station`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel("3")
        advanceUntilIdle()

        val state = viewModel.uiState.value as RadioDetailUiState.Success
        assertEquals("Radio Paradise Rock", state.station.name)
    }

    @Test
    fun `opening a station does not select or play it`() = runTest(mainDispatcherRule.dispatcher) {
        val before = nowPlayingStore.station.value
        val viewModel = createViewModel("3")
        advanceUntilIdle()

        val state = viewModel.uiState.value as RadioDetailUiState.Success
        assertEquals(before, nowPlayingStore.station.value)
        assertEquals(PlaybackState.Idle, state.playback)
        verify(exactly = 0) { player.play(any()) }
    }

    @Test
    fun `play press starts the station and state follows the player`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel("3")
        advanceUntilIdle()

        viewModel.onPlayPause()
        verify { player.play(RadioStationCatalog.STATIONS.first { it.id == "3" }) }

        nowPlayingStore.select(RadioStationCatalog.STATIONS.first { it.id == "3" })
        nowPlayingStore.updatePlaybackState(PlaybackState.Playing)
        assertEquals(PlaybackState.Playing, (viewModel.uiState.value as RadioDetailUiState.Success).playback)

        viewModel.onPlayPause()
        verify { player.pause() }
    }

    @Test
    fun `playback of another station is not shown as this one playing`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel("3")
        advanceUntilIdle()

        nowPlayingStore.select(RadioStationCatalog.STATIONS.first { it.id == "1" })
        nowPlayingStore.updatePlaybackState(PlaybackState.Playing)

        assertEquals(PlaybackState.Idle, (viewModel.uiState.value as RadioDetailUiState.Success).playback)
    }

    @Test
    fun `unknown id shows not found`() = runTest(mainDispatcherRule.dispatcher) {
        val viewModel = createViewModel("999")
        advanceUntilIdle()

        assertEquals(RadioDetailUiState.NotFound, viewModel.uiState.value)
    }

    @Test
    fun `failure shows user facing error`() = runTest(mainDispatcherRule.dispatcher) {
        scenarioStore.select(DemoScenario.ERROR)
        val viewModel = createViewModel("1")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is RadioDetailUiState.Error)
        assertTrue(!(state as RadioDetailUiState.Error).message.contains("station directory"))
    }
}
