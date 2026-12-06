package com.example.autodroid.core.media

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.example.autodroid.domain.model.RadioStation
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
    suspend fun connect(): Player
}

/**
 * [RadioPlayer] that drives a [Player] obtained from [connector] and mirrors the player's real
 * state (buffering/playing/paused/error and the current item) into [NowPlayingStore].
 *
 * All player access happens on [playerDispatcher] (the main thread in the app) because
 * `MediaController` requires it.
 */
class MediaControllerRadioPlayer(
    private val connector: PlayerConnector,
    private val store: NowPlayingStore,
    private val scope: CoroutineScope,
    private val playerDispatcher: CoroutineDispatcher
) : RadioPlayer {

    private val connectLock = Mutex()
    private var player: Player? = null
    private var lastError: PlaybackState.Error? = null

    init {
        store.playRequests.onEach { play(it) }.launchIn(scope)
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
            val connected = try {
                withContext(playerDispatcher) { ensureConnected() }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                lastError = PlaybackState.Error(PlaybackError.UNAVAILABLE)
                store.updatePlaybackState(lastError!!)
                return@launch
            }
            withContext(playerDispatcher) { block(connected) }
        }
    }

    private suspend fun ensureConnected(): Player = connectLock.withLock {
        player ?: connector.connect().also { connected ->
            connected.addListener(listener)
            player = connected
            publishState(connected)
        }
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

        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            mediaItem?.mediaId?.let(store::syncStation)
        }

        override fun onPlayerError(error: PlaybackException) {
            lastError = PlaybackState.Error(error.toPlaybackError())
            store.updatePlaybackState(lastError!!)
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
