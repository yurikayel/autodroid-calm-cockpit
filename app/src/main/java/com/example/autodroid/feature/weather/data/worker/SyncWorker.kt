package com.example.autodroid.feature.weather.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.autodroid.feature.weather.domain.util.CrashReporter
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

/**
 * Background worker responsible for keeping cached weather forecasts up to date.
 * Scheduled every 6 hours by [WeatherSyncScheduler]; dependencies come from the Hilt
 * singleton graph through [SyncWorkerEntryPoint], so the default WorkManager factory works.
 */
class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SyncWorkerEntryPoint {
        /** Resolves the singleton [LocationSyncer] from the application graph. */
        fun locationSyncer(): LocationSyncer

        /** Resolves the singleton [CrashReporter] for worker failure logging. */
        fun crashReporter(): CrashReporter
    }

    /**
     * Syncs all Room cities. Transient failures retry with WorkManager's exponential backoff,
     * at most [MAX_RUN_ATTEMPTS] times per period; permanent failures never retry.
     */
    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            SyncWorkerEntryPoint::class.java
        )
        val outcome = try {
            entryPoint.locationSyncer().syncAllLocations()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            entryPoint.crashReporter().recordException(e, "SyncWorker failed")
            LocationSyncer.Outcome.RETRY
        }
        return resultFor(outcome, runAttemptCount)
    }

    companion object {
        /** Attempts per period (first run + retries) before giving up until the next period. */
        const val MAX_RUN_ATTEMPTS = 3

        /** Maps a sync [outcome] to a WorkManager result, capping retries by [runAttemptCount]. */
        internal fun resultFor(outcome: LocationSyncer.Outcome, runAttemptCount: Int): Result =
            when (outcome) {
                LocationSyncer.Outcome.SUCCESS -> Result.success()
                LocationSyncer.Outcome.PERMANENT_FAILURE -> Result.failure()
                LocationSyncer.Outcome.RETRY ->
                    if (runAttemptCount + 1 >= MAX_RUN_ATTEMPTS) Result.failure() else Result.retry()
            }
    }
}
