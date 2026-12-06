package com.example.autodroid.core.media

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.autodroid.di.ApplicationScope
import com.example.autodroid.domain.usecase.GetRadioStationsUseCase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Module
@InstallIn(SingletonComponent::class)
object MediaModule {

    @Provides
    @Singleton
    @UnstableApi
    fun providePlayerConnector(@ApplicationContext context: Context): PlayerConnector =
        PlayerConnector { onDisconnected ->
            val token = SessionToken(context, ComponentName(context, RadioPlaybackService::class.java))
            val future = MediaController.Builder(context, token)
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) {
                        controller.release()
                        onDisconnected()
                    }
                })
                .buildAsync()
            suspendCancellableCoroutine<Player> { continuation ->
                future.addListener(
                    {
                        try {
                            continuation.resume(future.get())
                        } catch (e: Exception) {
                            continuation.resumeWithException(e)
                        }
                    },
                    Runnable::run
                )
                // Don't leak a controller that finishes connecting after the caller gave up.
                continuation.invokeOnCancellation { MediaController.releaseFuture(future) }
            }
        }

    @Provides
    @Singleton
    fun provideRadioPlayer(
        connector: PlayerConnector,
        store: NowPlayingStore,
        getRadioStations: GetRadioStationsUseCase,
        @ApplicationScope scope: CoroutineScope
    ): RadioPlayer = MediaControllerRadioPlayer(
        connector = connector,
        store = store,
        scope = scope,
        playerDispatcher = Dispatchers.Main.immediate,
        loadStations = { getRadioStations().getOrDefault(emptyList()) }
    )
}
