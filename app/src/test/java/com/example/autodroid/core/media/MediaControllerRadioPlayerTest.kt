package com.example.autodroid.core.media

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.testing.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MediaControllerRadioPlayerTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val testStations = List(3) { RadioStation("$it", "Station $it", "f$it", "Pop", "https://example.com/$it.mp3") }
    private val store = NowPlayingStore().apply { setStations(testStations) }
    private val listener = slot<Player.Listener>()

    private var fakeState = Player.STATE_IDLE
    private var fakeWhenReady = false
    private var fakePlaying = false
    private var fakeItems: List<androidx.media3.common.MediaItem> = emptyList()

    private val player: Player = mockk(relaxed = true) {
        every { addListener(capture(listener)) } returns Unit
        every { this@mockk.playbackState } answers { fakeState }
        every { this@mockk.playWhenReady } answers { fakeWhenReady }
        every { this@mockk.isPlaying } answers { fakePlaying }
        every { mediaItemCount } answers { fakeItems.size }
        every { getMediaItemAt(any()) } answers { fakeItems[firstArg()] }
        every { setMediaItems(any(), any<Int>(), any()) } answers { fakeItems = firstArg() }
        every { play() } answers { fakeWhenReady = true }
        every { pause() } answers {
            fakeWhenReady = false
            fakePlaying = false
        }
    }

    private fun TestScopeHolder.create() = MediaControllerRadioPlayer(
        connector = { player },
        store = store,
        scope = scope,
        playerDispatcher = mainDispatcherRule.dispatcher
    )

    private class TestScopeHolder(val scope: kotlinx.coroutines.CoroutineScope)

    private fun kotlinx.coroutines.test.TestScope.radio() =
        TestScopeHolder(backgroundScope).create()

    @Test
    fun `play loads the playlist at the station and starts the player`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = radio()
        radio.play(testStations[1])
        advanceUntilIdle()

        verify { player.setMediaItems(match { it.map { item -> item.mediaId } == listOf("0", "1", "2") }, 1, 0L) }
        verify { player.prepare() }
        verify { player.play() }
        assertEquals("1", store.station.value.id)
    }

    @Test
    fun `player events drive the store state`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = radio()
        radio.play(testStations[0])
        advanceUntilIdle()

        fakeState = Player.STATE_BUFFERING; fakeWhenReady = true
        listener.captured.onPlaybackStateChanged(Player.STATE_BUFFERING)
        assertEquals(PlaybackState.Buffering, store.playbackState.value)

        fakeState = Player.STATE_READY; fakePlaying = true
        listener.captured.onIsPlayingChanged(true)
        assertEquals(PlaybackState.Playing, store.playbackState.value)

        fakePlaying = false
        listener.captured.onIsPlayingChanged(false)
        assertEquals(PlaybackState.Paused, store.playbackState.value)
    }

    @Test
    fun `player error surfaces as error state and retry clears it`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = radio()
        radio.play(testStations[0])
        advanceUntilIdle()

        listener.captured.onPlayerError(
            PlaybackException("down", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        )
        assertEquals(PlaybackState.Error(PlaybackError.NETWORK), store.playbackState.value)

        listener.captured.onPlayerError(
            PlaybackException("bad", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
        )
        assertEquals(PlaybackState.Error(PlaybackError.UNAVAILABLE), store.playbackState.value)

        fakeState = Player.STATE_READY; fakePlaying = true
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals(PlaybackState.Playing, store.playbackState.value)
    }

    @Test
    fun `connection failure becomes an error state`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = MediaControllerRadioPlayer(
            connector = { throw IllegalStateException("service unavailable") },
            store = store,
            scope = backgroundScope,
            playerDispatcher = mainDispatcherRule.dispatcher
        )
        radio.play(testStations[0])
        advanceUntilIdle()

        assertEquals(PlaybackState.Error(PlaybackError.UNAVAILABLE), store.playbackState.value)
    }

    @Test
    fun `toggle pauses while playing and resumes when paused`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = radio()
        radio.play(testStations[0])
        advanceUntilIdle()
        fakeState = Player.STATE_READY; fakePlaying = true

        radio.togglePlayPause()
        advanceUntilIdle()
        verify { player.pause() }

        radio.togglePlayPause()
        advanceUntilIdle()
        verify(atLeast = 2) { player.play() }
    }

    @Test
    fun `next and previous start the neighbouring station`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = radio()
        radio.play(testStations[0])
        advanceUntilIdle()

        radio.next()
        advanceUntilIdle()
        assertEquals("1", store.station.value.id)
        verify { player.seekTo(1, 0L) }

        radio.previous()
        radio.previous()
        advanceUntilIdle()
        assertEquals("2", store.station.value.id)
        verify { player.seekTo(2, 0L) }
    }

    @Test
    fun `station change from the system UI syncs the store`() = runTest(mainDispatcherRule.dispatcher) {
        val radio = radio()
        radio.play(testStations[0])
        advanceUntilIdle()

        listener.captured.onMediaItemTransition(
            testStations[2].toMediaItem(),
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        )

        assertEquals("2", store.station.value.id)
    }
}
