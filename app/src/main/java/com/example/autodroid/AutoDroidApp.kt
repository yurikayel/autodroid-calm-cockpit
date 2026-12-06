package com.example.autodroid

import android.app.Application
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.autodroid.feature.weather.data.worker.WeatherSyncScheduler
import com.example.autodroid.feature.weather.domain.util.CrashReporter
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject

@HiltAndroidApp
class AutoDroidApp : Application(), ImageLoaderFactory {

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var crashReporter: CrashReporter

    override fun onCreate() {
        super.onCreate()
        scheduleWeatherSync()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .crossfade(true)
            .build()
    }

    /**
     * Registers the 6 h weather sync. WorkManager is initialised by its default startup
     * provider; if that is unavailable (e.g. some host-test environments) the app keeps running
     * and simply relies on foreground refreshes.
     */
    private fun scheduleWeatherSync() {
        try {
            WeatherSyncScheduler.schedule(WorkManager.getInstance(this))
        } catch (e: IllegalStateException) {
            crashReporter.recordException(e, "WorkManager unavailable; periodic weather sync not scheduled")
        }
    }
}
