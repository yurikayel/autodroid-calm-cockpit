package com.example.autodroid.core.media

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.example.autodroid.domain.model.RadioStation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Supplies the (remote) [Player], normally a `MediaController` bound to [RadioPlaybackService]. */
fun interface PlayerConnector {
    /** [onDisconnected] is invoked (on the player thread) when the session goes away. */
    suspend fun connect(onDisconnected: () -> Unit): Player
}

/**
 * [RadioPlayer] that drives a [Player] obtained from [connector] and mirrors the player's real
 * state (buffering/playing/paused/error and the current item) into [NowPlayingStore].
 *
 * Player access and all mutable state ([player], [lastError]) are confined to [playerDispatcher]
 * (the main thread in the app), which `MediaController` requires anyway.
 *
 * [loadStations] runs once at construction so the store has a station list (and a selected
 * station) at app start, before the user opens the radio screen.
 */
class MediaControllerRadioPlayer(
    private val connector: PlayerConnector,
    private val store: NowPlayingStore,
    private val scope: CoroutineScope,
    private val playerDispatcher: CoroutineDispatcher,
    loadStations: suspend () -> List<RadioStation> = { emptyList() }
) : RadioPlayer {

    private val connectLock = Mutex()
    private var player: Player? = null
    private var lastError: PlaybackState.Error? = null

    init {
        store.playRequests.onEach { play(it) }.launchIn(scope)
        scope.launch {
            val stations = loadStations()
            if (stations.isNotEmpty() && store.stations.value.isEmpty()) store.setStations(stations)
        }
    }

    override fun play(station: RadioStation) {
        launchOnPlayer { player ->
            store.select(station)
            lastError = null
            val stations = store.stations.value.ifEmpty { listOf(station) }
            val items = stations.map { it.toMediaItem() }
            val index = stations.indexOfFirst { it.id == station.id }.coerceAtLeast(0)
            val loaded = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
            if (loaded == stations.map { it.id }) {
                player.seekTo(index, 0L)
            } else {
                player.setMediaItems(items, index, 0L)
            }
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.prepare()
            player.play()
            publishState(player)
        }
    }

    override fun pause() {
        launchOnPlayer { it.pause() }
    }

    override fun resume() {
        launchOnPlayer { player ->
            if (player.mediaItemCount == 0 || lastError != null) {
                play(store.station.value)
            } else {
                player.play()
            }
        }
    }

    override fun togglePlayPause() {
        launchOnPlayer { player ->
            if (player.playWhenReady && lastError == null && player.playbackState != Player.STATE_IDLE) {
                player.pause()
            } else if (store.station.value.streamUrl.isNotEmpty() || player.mediaItemCount > 0) {
                resume()
            }
        }
    }

    override fun next() = store.next()

    override fun previous() = store.previous()

    private fun launchOnPlayer(block: suspend (Player) -> Unit) {
        scope.launch {
            withContext(playerDispatcher) {
                val connected = try {
                    ensureConnected()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    val error = PlaybackState.Error(PlaybackError.UNAVAILABLE)
                    lastError = error
                    store.updatePlaybackState(error)
                    return@withContext
                }
                block(connected)
            }
        }
    }

    private suspend fun ensureConnected(): Player = connectLock.withLock {
        player ?: connector.connect(onDisconnected = ::onDisconnected).also { connected ->
            connected.addListener(listener)
            player = connected
            // Pick up whatever the session is already doing (e.g. started from the system UI).
            connected.currentMediaItem?.mediaId?.takeIf { it.isNotEmpty() }?.let(store::syncStation)
            publishState(connected)
        }
    }

    private fun onDisconnected() {
        player?.removeListener(listener)
        player = null
        lastError = null
        store.updatePlaybackState(PlaybackState.Idle)
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) lastError = null
            player?.let(::publishState)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            player?.let(::publishState)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            player?.let(::publishState)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem?.mediaId?.let(store::syncStation)
        }

        override fun onPlayerError(error: PlaybackException) {
            val failure = PlaybackState.Error(error.toPlaybackError())
            lastError = failure
            store.updatePlaybackState(failure)
        }
    }

    private fun publishState(player: Player) {
        lastError?.let {
            store.updatePlaybackState(it)
            return
        }
        val state = when (player.playbackState) {
            Player.STATE_BUFFERING -> if (player.playWhenReady) PlaybackState.Buffering else PlaybackState.Paused
            Player.STATE_READY -> if (player.isPlaying) PlaybackState.Playing else PlaybackState.Paused
            else -> PlaybackState.Idle
        }
        store.updatePlaybackState(state)
    }

    private fun PlaybackException.toPlaybackError(): PlaybackError = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> PlaybackError.NETWORK
        else -> PlaybackError.UNAVAILABLE
    }
}
