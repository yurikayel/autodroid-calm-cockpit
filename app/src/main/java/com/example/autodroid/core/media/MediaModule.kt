package com.example.autodroid.core.media

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.autodroid.di.ApplicationScope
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
    fun providePlayerConnector(@ApplicationContext context: Context): PlayerConnector = PlayerConnector {
        val token = SessionToken(context, ComponentName(context, RadioPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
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
            continuation.invokeOnCancellation { future.cancel(false) }
        }
    }

    @Provides
    @Singleton
    fun provideRadioPlayer(
        connector: PlayerConnector,
        store: NowPlayingStore,
        @ApplicationScope scope: CoroutineScope
    ): RadioPlayer = MediaControllerRadioPlayer(connector, store, scope, Dispatchers.Main.immediate)
}
