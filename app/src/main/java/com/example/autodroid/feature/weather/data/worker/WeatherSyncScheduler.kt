package com.example.autodroid.feature.weather.data.worker

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.autodroid.feature.weather.domain.model.CachePolicy
import java.util.concurrent.TimeUnit

/**
 * Registers the periodic [SyncWorker].
 *
 * - Unique name [UNIQUE_WORK_NAME] with [ExistingPeriodicWorkPolicy.UPDATE], so calling this on
 *   every app start is idempotent and spec changes (interval, constraints) still roll out.
 * - Period = [CachePolicy.WEATHER_TTL_MS] (6 h), matching the forecast TTL.
 * - Runs only on a connected network; failed runs back off exponentially from
 *   [BACKOFF_DELAY_MINUTES].
 */
object WeatherSyncScheduler {

    const val UNIQUE_WORK_NAME = "weather-periodic-sync"
    const val BACKOFF_DELAY_MINUTES = 15L

    /** Builds the periodic request; exposed for tests. */
    fun buildRequest(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<SyncWorker>(CachePolicy.WEATHER_TTL_MS, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY_MINUTES, TimeUnit.MINUTES)
            .build()

    /** Enqueues (or updates) the unique periodic sync. */
    fun schedule(workManager: WorkManager) {
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            buildRequest()
        )
    }
}
