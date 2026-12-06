package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.image.PlaceImagePrefetcher
import com.example.autodroid.feature.weather.data.local.WeatherTransactionRunner
import com.example.autodroid.feature.weather.data.local.dao.WeatherDao
import com.example.autodroid.feature.weather.data.local.entity.DailyForecastEntity
import com.example.autodroid.feature.weather.data.local.entity.LocationEntity
import com.example.autodroid.feature.weather.data.mapper.toEntity
import com.example.autodroid.feature.weather.data.remote.ForecastApi
import com.example.autodroid.feature.weather.data.remote.MarineApi
import com.example.autodroid.feature.weather.data.remote.WikipediaPlaceImageResolver
import com.example.autodroid.feature.weather.data.remote.dto.DailyForecastDto
import com.example.autodroid.feature.weather.domain.model.AppResult
import com.example.autodroid.feature.weather.domain.model.CachePolicy
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.model.WeatherForecast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches Open-Meteo forecast + marine data and persists it under the canonical city id.
 *
 * Singleton: [refreshLocks] must be shared by every caller (repository, prefetch, route) so
 * concurrent refreshes of one city collapse into a single network round-trip.
 */
@Singleton
class WeatherForecastCollaborator @Inject constructor(
    private val forecastApi: ForecastApi,
    private val marineApi: MarineApi,
    private val placeImageResolver: WikipediaPlaceImageResolver,
    private val placeImagePrefetcher: PlaceImagePrefetcher,
    private val weatherDao: WeatherDao,
    private val historyCollaborator: WeatherHistoryCollaborator,
    private val transactionRunner: WeatherTransactionRunner,
    private val clock: Clock
) {

    /** One lock per canonical location id; the map is bounded by the cached-city count. */
    private val refreshLocks = ConcurrentHashMap<Long, Mutex>()

    /**
     * Refreshes [location] unless Room already holds a fresh forecast.
     *
     * Concurrent calls for the same canonical city are serialised: a caller that waited on the
     * lock re-checks Room and skips the network when another caller refreshed in the meantime
     * (even with [force], a refresh that completed after this call started counts as forced).
     */
    suspend fun refreshForecast(location: Location, force: Boolean): AppResult<Unit> {
        return try {
            val requestedAt = clock.millis()
            val canonical = historyCollaborator.resolveCanonicalLocation(location)
            val existing = refreshLocks.getOrPut(canonical.id) { Mutex() }.withLock {
                refreshIfStale(canonical, force, requestedAt)
            }
            refreshPlaceImageIfNeeded(canonical, existing, clock.millis())
            Result.Success(Unit)
        } catch (e: Exception) {
            Result.Error(e.toAppError())
        }
    }

    /** Fetches + persists when stale; returns the (possibly updated) Room row. */
    private suspend fun refreshIfStale(
        canonical: Location,
        force: Boolean,
        requestedAt: Long
    ): LocationEntity? {
        val existing = weatherDao.getLocation(canonical.id)
        val hasDays = weatherDao.getDailyForecasts(canonical.id).isNotEmpty()
        val lastUpdated = existing?.lastUpdated ?: 0L
        val now = clock.millis()
        val refreshedWhileWaiting = hasDays && existing != null && lastUpdated >= requestedAt
        val fresh = CachePolicy.isWeatherFresh(lastUpdated, hasDays, now)
        if (refreshedWhileWaiting || (!force && fresh)) {
            historyCollaborator.backfillCountryCode(canonical.id, canonical.countryCode, existing?.countryCode)
            return existing
        }
        val forecast = fetchRemoteForecast(canonical, existing)
        persistRefreshedForecast(forecast, now)
        historyCollaborator.evictStaleLocationsIfNeeded()
        return weatherDao.getLocation(canonical.id)
    }

    /**
     * Writes the forecast. The current row is re-read inside the transaction so a
     * `markLocationViewed` / image update that landed during the network call is preserved
     * rather than overwritten by the REPLACE insert.
     */
    private suspend fun persistRefreshedForecast(forecast: WeatherForecast, now: Long) {
        val locationId = forecast.location.id
        transactionRunner.inTransaction {
            val current = weatherDao.getLocation(locationId)
            weatherDao.insertLocationWithForecast(
                location = forecast.location.copy(
                    countryCode = forecast.location.countryCode ?: current?.countryCode,
                    imageUrl = forecast.location.imageUrl ?: current?.imageUrl
                ).toEntity(
                    lastUpdated = now,
                    lastViewedAt = current?.lastViewedAt ?: 0L,
                    placeMetadataUpdatedAt = current?.placeMetadataUpdatedAt ?: 0L
                ),
                forecasts = forecast.dailyForecasts.map { it.toEntity(locationId) }
            )
        }
    }

    private suspend fun refreshPlaceImageIfNeeded(
        location: Location,
        existing: LocationEntity?,
        now: Long
    ) {
        val cachedUrl = location.imageUrl ?: existing?.imageUrl
        val metadataAt = existing?.placeMetadataUpdatedAt ?: 0L
        if (!CachePolicy.shouldFetchPlaceImage(cachedUrl, metadataAt, now)) {
            placeImagePrefetcher.prefetch(cachedUrl)
            return
        }
        val resolved = placeImageResolver.resolve(location.name, location.country)
        val finalUrl = resolved ?: cachedUrl
        weatherDao.updatePlaceImage(
            locationId = location.id,
            imageUrl = finalUrl,
            timestamp = now
        )
        placeImagePrefetcher.prefetch(finalUrl)
    }

    private suspend fun fetchRemoteForecast(
        location: Location,
        existing: LocationEntity?
    ): WeatherForecast = coroutineScope {
        val forecastDeferred = async {
            forecastApi.getForecast(
                latitude = location.latitude,
                longitude = location.longitude
            )
        }
        val waveDeferred = async { fetchWaveHeightsByDate(location) }
        val forecastResponse = forecastDeferred.await()
        val waveByDate = waveDeferred.await()
        val hasSeaAccess = waveByDate?.values?.any { it != null } ?: location.hasSeaAccess
        WeatherForecast(
            location = location.copy(
                hasSeaAccess = hasSeaAccess,
                imageUrl = location.imageUrl ?: existing?.imageUrl
            ),
            dailyForecasts = mapDailyForecasts(forecastResponse.daily, waveByDate)
        )
    }

    suspend fun getForecastRemote(location: Location): AppResult<WeatherForecast> {
        return try {
            coroutineScope {
                val weatherDeferred = async {
                    fetchRemoteForecast(location, existing = null)
                }
                val imageDeferred = async {
                    placeImageResolver.resolve(location.name, location.country)
                }
                val weather = weatherDeferred.await()
                val imageUrl = imageDeferred.await()
                Result.Success(
                    weather.copy(location = weather.location.copy(imageUrl = imageUrl))
                )
            }
        } catch (e: Exception) {
            Result.Error(e.toAppError())
        }
    }

    /**
     * Maps the column-oriented Open-Meteo arrays to days.
     *
     * A day missing any required value (date, weather code, temperatures, precipitation,
     * snowfall, wind) is dropped instead of defaulting to `0` — `weatherCode 0` means "clear
     * sky" and `0 °C` / `0 mm` are plausible readings, so a default would silently fabricate
     * weather. If no complete day remains the refresh fails and the previous cache is kept.
     */
    private fun mapDailyForecasts(
        daily: DailyForecastDto,
        waveByDate: Map<String, Double?>?
    ): List<DailyForecast> {
        val days = daily.time.indices.mapNotNull { i -> completeDayOrNull(daily, i, waveByDate) }
        if (days.isEmpty()) throw IncompleteForecastException(daily.time.size)
        return days
    }

    private fun completeDayOrNull(
        daily: DailyForecastDto,
        i: Int,
        waveByDate: Map<String, Double?>?
    ): DailyForecast? {
        val date = daily.time.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return null
        return DailyForecast(
            date = date,
            weatherCode = daily.weatherCode.getOrNull(i) ?: return null,
            maxTemp = daily.temperature2mMax.getOrNull(i) ?: return null,
            minTemp = daily.temperature2mMin.getOrNull(i) ?: return null,
            precipitationSum = daily.precipitationSum.getOrNull(i) ?: return null,
            snowfallSum = daily.snowfallSum.getOrNull(i) ?: return null,
            maxWindSpeed = daily.windSpeed10mMax.getOrNull(i) ?: return null,
            waveHeightMax = waveByDate?.get(date)
        )
    }

    private suspend fun fetchWaveHeightsByDate(location: Location): Map<String, Double?>? {
        return try {
            val marine = marineApi.getMarine(
                latitude = location.latitude,
                longitude = location.longitude
            )
            val marineDaily = marine.daily ?: return null
            marineDaily.time.indices.associateBy({ marineDaily.time[it] }) { i ->
                marineDaily.waveHeightMax.getOrNull(i)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun DailyForecast.toEntity(locationId: Long) = DailyForecastEntity(
        locationId = locationId,
        date = date,
        maxTemp = maxTemp,
        minTemp = minTemp,
        weatherCode = weatherCode,
        precipitationSum = precipitationSum,
        maxWindSpeed = maxWindSpeed,
        snowfallSum = snowfallSum,
        waveHeightMax = waveHeightMax
    )
}

/** Open-Meteo answered, but not a single day had every required field. */
internal class IncompleteForecastException(dayCount: Int) :
    IllegalStateException("Forecast response had no complete day out of $dayCount")
