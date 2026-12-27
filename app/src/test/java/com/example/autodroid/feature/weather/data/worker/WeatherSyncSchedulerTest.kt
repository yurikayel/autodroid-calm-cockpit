package com.example.autodroid.feature.weather.data.worker

import android.app.Application
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.autodroid.feature.weather.domain.model.CachePolicy
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WeatherSyncSchedulerTest {

    private lateinit var workManager: WorkManager

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build()
        )
        workManager = WorkManager.getInstance(context)
    }

    @Test
    fun `schedule enqueues one unique periodic network-bound work`() {
        WeatherSyncScheduler.schedule(workManager)
        WeatherSyncScheduler.schedule(workManager) // app restart: must stay unique

        val infos = workManager.getWorkInfosForUniqueWork(WeatherSyncScheduler.UNIQUE_WORK_NAME).get()

        assertEquals(1, infos.size)
        val info = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertEquals(CachePolicy.WEATHER_TTL_MS, info.periodicityInfo?.repeatIntervalMillis)
    }

    @Test
    fun `request uses exponential backoff`() {
        val spec = WeatherSyncScheduler.buildRequest().workSpec

        assertEquals(BackoffPolicy.EXPONENTIAL, spec.backoffPolicy)
        assertEquals(TimeUnit.MINUTES.toMillis(WeatherSyncScheduler.BACKOFF_DELAY_MINUTES), spec.backoffDelayDuration)
        assertEquals(SyncWorker::class.java.name, spec.workerClassName)
    }
}
