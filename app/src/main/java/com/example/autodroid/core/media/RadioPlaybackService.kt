package com.example.autodroid.core.media

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.usecase.GetRadioStationsUseCase
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Owns the ExoPlayer and exposes it as a media session so the system (notification, lock screen,
 * Android Automotive media UI) can control playback and browse the station list. Being a
 * [MediaLibraryService] also registers the `MediaBrowserService` interface automotive media
 * centers look for.
 */
@UnstableApi // SessionError and the service base class use Media3 APIs still marked unstable
@AndroidEntryPoint
class RadioPlaybackService : MediaLibraryService() {

    @Inject lateinit var getRadioStations: GetRadioStationsUseCase
    @Inject lateinit var nowPlayingStore: NowPlayingStore

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var session: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply { repeatMode = Player.REPEAT_MODE_ALL }
        player = exoPlayer
        session = MediaLibrarySession.Builder(this, exoPlayer, LibraryCallback()).build()
        // Make the list available to the app-side store even when playback starts from system UI.
        serviceScope.launch {
            getRadioStations().onSuccess { nowPlayingStore.setStations(it) }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing in the background; stop only when nothing is playing.
        if (player?.playWhenReady != true) stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        player?.release()
        session = null
        player = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            LibraryResult.ofItem(
                MediaItem.Builder()
                    .setMediaId(ROOT_ID)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Radio")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                            .build()
                    )
                    .build(),
                params
            )
        )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val result = if (parentId == ROOT_ID) {
                    stations().map { it.toMediaItem() }.let { items ->
                        LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
                    }
                } else {
                    LibraryResult.ofItemList(ImmutableList.of(), params)
                }
                future.set(result)
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                val station = stations().firstOrNull { it.id == mediaId }
                future.set(
                    if (station != null) {
                        LibraryResult.ofItem(station.toMediaItem(), null)
                    } else {
                        LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    }
                )
            }
            return future
        }

        // The service is exported so the system/automotive media UI can bind; refuse every other
        // app and grant trusted callers only Media3 default session/library and player commands.
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult = resolveConnection(controller)

        // Controllers only get to name a station; the stream URL always comes from our catalog.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch {
                future.set(resolveMediaItems(mediaItems, stations()).toMutableList())
            }
            return future
        }
    }

    private suspend fun stations(): List<RadioStation> {
        nowPlayingStore.stations.value.takeIf { it.isNotEmpty() }?.let { return it }
        return getRadioStations().getOrDefault(emptyList()).also { nowPlayingStore.setStations(it) }
    }

    internal companion object {
        const val ROOT_ID = "radio_root"

        /**
         * Grants only Media3's default session/library and player commands (zero custom commands)
         * to trusted controllers; rejects every untrusted caller.
         */
        fun resolveConnection(controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            if (controller.isTrusted) {
                MediaSession.ConnectionResult.accept(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                )
            } else {
                MediaSession.ConnectionResult.reject()
            }
    }
}
