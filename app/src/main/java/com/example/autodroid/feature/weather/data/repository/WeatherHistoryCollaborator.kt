package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.local.WeatherTransactionRunner
import com.example.autodroid.feature.weather.data.local.dao.WeatherDao
import com.example.autodroid.feature.weather.data.local.entity.LocationEntity
import com.example.autodroid.feature.weather.data.mapper.toDomain
import com.example.autodroid.feature.weather.data.mapper.toEntity
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.util.toIsoCountryCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns city identity in Room: canonical id resolution, history (last viewed) and eviction.
 *
 * Singleton so [identityMutex] serialises every check-then-insert on city rows app-wide.
 */
@Singleton
class WeatherHistoryCollaborator @Inject constructor(
    private val weatherDao: WeatherDao,
    private val transactionRunner: WeatherTransactionRunner,
    private val clock: Clock
) {

    /** Serialises lookup→insert/rekey so two concurrent views cannot create duplicate rows. */
    private val identityMutex = Mutex()

    suspend fun resolveCanonicalLocation(location: Location): Location {
        val duplicate = if (weatherDao.getLocation(location.id) != null) {
            null
        } else {
            findDuplicateLocation(location)
        }
        val preferIncoming = duplicate != null && location.id > 0L && duplicate.id < 0L
        return when {
            duplicate == null || preferIncoming -> location
            else -> location.copy(id = duplicate.id)
        }
    }

    suspend fun markLocationViewed(location: Location) = identityMutex.withLock {
        markLocationViewedLocked(location)
    }

    private suspend fun markLocationViewedLocked(location: Location) {
        val now = clock.millis()
        val existingById = weatherDao.getLocation(location.id)
        if (existingById != null) {
            weatherDao.updateLastViewedAt(location.id, now)
            backfillCountryCode(location.id, location.countryCode, existingById.countryCode)
            return
        }

        val duplicate = findDuplicateLocation(location)
        if (duplicate != null) {
            mergeViewedLocation(incoming = location, existing = duplicate, now = now)
            return
        }

        weatherDao.insertLocation(
            location.toEntity(lastUpdated = now, lastViewedAt = now)
        )
    }

    /**
     * Existing Room row that represents the same city as [location] under another id, or null.
     *
     * Proximity (≤ [LocationHistoryDeduper.PROXIMITY_DEGREES]) wins; otherwise a name+country
     * match is accepted only within [LocationHistoryDeduper.NAME_MATCH_MAX_KM] so homonyms in
     * one country stay separate. Rows with a different positive (GeoNames) id are never merged,
     * nor are two different hub/catalog ids with different names (capital vs suburb seeds).
     * The nearest candidate wins; ties go to the most recently viewed.
     */
    suspend fun findDuplicateLocation(location: Location): LocationEntity? {
        val near = weatherDao.findLocationsNear(
            latitude = location.latitude,
            longitude = location.longitude,
            delta = LocationHistoryDeduper.PROXIMITY_DEGREES
        ).filter { isMergeable(location, it) }
        nearest(location, near)?.let { return it }

        val name = location.name.trim()
        if (name.isEmpty()) return null
        val country = location.country?.trim().orEmpty()
        val homonymSafe = weatherDao.findLocationsByNameAndCountry(name = name, country = country)
            .filter { isMergeable(location, it) }
            .filter { distanceKm(location, it) <= LocationHistoryDeduper.NAME_MATCH_MAX_KM }
        return nearest(location, homonymSafe)
    }

    private fun isMergeable(location: Location, row: LocationEntity): Boolean =
        !LocationHistoryDeduper.areDistinctAuthoritativeIds(location.id, row.id) &&
            !LocationHistoryDeduper.areDistinctCuratedSeeds(location.id, location.name, row.id, row.name)

    private fun nearest(location: Location, rows: List<LocationEntity>): LocationEntity? =
        rows.minWithOrNull(
            compareBy<LocationEntity> { distanceKm(location, it) }.thenByDescending { it.lastViewedAt }
        )

    private fun distanceKm(location: Location, row: LocationEntity): Double =
        LocationHistoryDeduper.distanceKm(location.latitude, location.longitude, row.latitude, row.longitude)

    private suspend fun mergeViewedLocation(incoming: Location, existing: LocationEntity, now: Long) {
        val preferIncomingId = incoming.id > 0L && existing.id < 0L
        if (preferIncomingId) {
            val merged = incoming.copy(
                imageUrl = incoming.imageUrl ?: existing.imageUrl,
                countryCode = incoming.countryCode ?: existing.countryCode
            )
            weatherDao.rekeyLocation(
                oldId = existing.id,
                newLocation = merged.toEntity(
                    lastUpdated = existing.lastUpdated,
                    lastViewedAt = now,
                    placeMetadataUpdatedAt = existing.placeMetadataUpdatedAt
                )
            )
        } else {
            weatherDao.updateLastViewedAt(existing.id, now)
            backfillCountryCode(existing.id, incoming.countryCode, existing.countryCode)
        }
    }

    suspend fun backfillCountryCode(locationId: Long, incoming: String?, existing: String?) {
        if (!existing.isNullOrBlank()) return
        val code = incoming.toIsoCountryCode() ?: return
        weatherDao.updateCountryCode(locationId, code)
    }

    fun observeRecentLocations(limit: Int): Flow<List<Location>> {
        val fetchLimit = (limit * DEDUPE_FETCH_MULTIPLIER).coerceAtLeast(limit)
        return weatherDao.getRecentLocationsFlow(fetchLimit).map { entities ->
            LocationHistoryDeduper.collapse(entities)
                .take(limit)
                .map { it.toDomain() }
        }
    }

    /**
     * Trims Room to [MAX_CACHED_LOCATIONS]: never-viewed prefetch rows go first (oldest forecast
     * first), then the least recently viewed. Count → select → delete runs in one transaction so
     * a concurrent insert cannot make it over- or under-evict.
     */
    suspend fun evictStaleLocationsIfNeeded() {
        transactionRunner.inTransaction {
            val overflow = weatherDao.getLocationCount() - MAX_CACHED_LOCATIONS
            if (overflow <= 0) return@inTransaction

            weatherDao.getUnviewedOldestIds(overflow).forEach { locationId ->
                weatherDao.deleteLocationWithForecasts(locationId)
            }
            val remaining = weatherDao.getLocationCount() - MAX_CACHED_LOCATIONS
            if (remaining <= 0) return@inTransaction
            weatherDao.getLeastRecentlyViewedIds(remaining).forEach { locationId ->
                weatherDao.deleteLocationWithForecasts(locationId)
            }
        }
    }

    companion object {
        const val MAX_CACHED_LOCATIONS = 100
        const val DEDUPE_FETCH_MULTIPLIER = 3
    }
}
