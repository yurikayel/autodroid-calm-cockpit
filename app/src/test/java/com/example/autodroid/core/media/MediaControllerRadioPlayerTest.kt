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
        connector = { _ -> player },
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
            connector = { _ -> throw IllegalStateException("service unavailable") },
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

    @Test
    fun `stations are loaded at startup without any user action`() = runTest(mainDispatcherRule.dispatcher) {
        val fresh = NowPlayingStore()
        MediaControllerRadioPlayer(
            connector = { _ -> player },
            store = fresh,
            scope = backgroundScope,
            playerDispatcher = mainDispatcherRule.dispatcher,
            loadStations = { testStations }
        )
        advanceUntilIdle()

        assertEquals(testStations.first(), fresh.station.value)
    }

    @Test
    fun `connecting picks up the station the session is already on`() = runTest(mainDispatcherRule.dispatcher) {
        every { player.currentMediaItem } returns testStations[2].toMediaItem()
        val radio = radio()
        radio.pause()
        advanceUntilIdle()

        assertEquals("2", store.station.value.id)
    }

    @Test
    fun `disconnect resets state and the next command reconnects`() = runTest(mainDispatcherRule.dispatcher) {
        var onDisconnected: () -> Unit = {}
        var connects = 0
        val radio = MediaControllerRadioPlayer(
            connector = { callback -> connects++; onDisconnected = callback; player },
            store = store,
            scope = backgroundScope,
            playerDispatcher = mainDispatcherRule.dispatcher
        )
        radio.play(testStations[0])
        advanceUntilIdle()
        fakeState = Player.STATE_READY; fakePlaying = true
        listener.captured.onIsPlayingChanged(true)
        assertEquals(PlaybackState.Playing, store.playbackState.value)

        onDisconnected()
        assertEquals(PlaybackState.Idle, store.playbackState.value)

        radio.play(testStations[1])
        advanceUntilIdle()
        assertEquals(2, connects)
    }

    @Test
    fun `controller supplied uris are ignored when resolving media items`() {
        val hostile = androidx.media3.common.MediaItem.Builder()
            .setMediaId("1")
            .setUri("file:///data/data/com.example.autodroid/databases/secret.db")
            .setRequestMetadata(
                androidx.media3.common.MediaItem.RequestMetadata.Builder()
                    .setMediaUri(android.net.Uri.parse("content://evil/steal")).build()
            )
            .build()
        val unknown = androidx.media3.common.MediaItem.Builder().setMediaId("nope").setUri("https://evil.example/x").build()

        val resolved = resolveMediaItems(listOf(hostile, unknown), testStations)

        assertEquals(1, resolved.size)
        assertEquals("1", resolved.single().mediaId)
        assertEquals(testStations[1].streamUrl, resolved.single().localConfiguration?.uri.toString())
    }
}
