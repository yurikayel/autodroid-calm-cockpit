package com.example.autodroid.feature.weather.data.worker

import com.example.autodroid.feature.weather.data.local.dao.WeatherDao
import com.example.autodroid.feature.weather.data.mapper.toDomain
import com.example.autodroid.feature.weather.data.repository.isTransient
import com.example.autodroid.feature.weather.domain.model.AppError
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.repository.WeatherRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

/**
 * Refreshes forecasts for locations currently stored in Room.
 * Extracted from [SyncWorker] so sync behaviour can be unit tested without WorkManager.
 *
 * Viewed cities are always eligible (TTL skip happens inside [WeatherRepository.refreshForecast]).
 * Never-opened country-warm rows are capped per run so a 100-city cache cannot fan out ~200
 * Open-Meteo calls every 6 hours.
 *
 * Refreshes run in small concurrent chunks with a short delay between batches to reduce
 * Open-Meteo rate-limit pressure. One failing city never aborts the others.
 */
class LocationSyncer @Inject constructor(
    private val repository: WeatherRepository,
    private val weatherDao: WeatherDao
) {

    /** Aggregate result of one sync pass. */
    enum class Outcome {
        /** Every selected city refreshed (or was already fresh). */
        SUCCESS,

        /**
         * At least one city failed with a transient error (offline, timeout, 429, 5xx).
         * Retrying soon is worthwhile; cities that succeeded are TTL-skipped on the retry.
         */
        RETRY,

        /**
         * Only permanent errors (404, other 4xx, parse failures). Retrying cannot help, so the
         * run is reported as done and the next periodic run tries again.
         */
        PERMANENT_FAILURE
    }

    /**
     * Refreshes viewed cities plus a bounded set of oldest unviewed prefetch rows,
     * in chunks of [CHUNK_SIZE].
     */
    suspend fun syncAllLocations(): Outcome {
        val cached = weatherDao.getAllLocations()
        if (cached.isEmpty()) {
            return Outcome.SUCCESS
        }
        val viewed = cached.filter { it.lastViewedAt > 0L }
        val unviewed = cached
            .filter { it.lastViewedAt == 0L }
            .sortedBy { it.lastUpdated }
            .take(MAX_UNVIEWED_SYNC)
        val locations = viewed + unviewed

        val errors = mutableListOf<AppError>()
        locations.chunked(CHUNK_SIZE).forEachIndexed { batchIndex, chunk ->
            if (batchIndex > 0) {
                delay(BATCH_STAGGER_MS.milliseconds)
            }
            coroutineScope {
                val batchResults = chunk.map { locationEntity ->
                    async { repository.refreshForecast(locationEntity.toDomain()) }
                }.awaitAll()
                batchResults.filterIsInstance<Result.Error<AppError>>().mapTo(errors) { it.error }
            }
        }

        return when {
            errors.isEmpty() -> Outcome.SUCCESS
            errors.any { it.isTransient() } -> Outcome.RETRY
            else -> Outcome.PERMANENT_FAILURE
        }
    }

    private companion object {
        const val CHUNK_SIZE = 3
        const val BATCH_STAGGER_MS = 400
        const val MAX_UNVIEWED_SYNC = 16
    }
}
