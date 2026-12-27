package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.remote.GeocodingApi
import com.example.autodroid.feature.weather.data.remote.NominatimApi
import com.example.autodroid.feature.weather.data.remote.dto.NominatimResponse
import com.example.autodroid.feature.weather.domain.model.AppResult
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.util.toIsoCountryCode
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Forward search (Open-Meteo / GeoNames) and reverse geocoding (Nominatim).
 *
 * Singleton so [reverseCache] survives across screens: GPS fixes and map pins repeat the same
 * neighbourhood constantly, and Nominatim's usage policy asks clients to cache results.
 */
@Singleton
class WeatherGeocodingCollaborator @Inject constructor(
    private val geocodingApi: GeocodingApi,
    private val nominatimApi: NominatimApi,
    private val historyCollaborator: WeatherHistoryCollaborator
) {

    private val reverseCache = ReverseGeocodeCache(REVERSE_CACHE_SIZE)

    suspend fun searchCity(query: String): AppResult<List<Location>> {
        return try {
            val response = geocodingApi.searchCity(query)
            val locations = response.results?.map { dto ->
                Location(
                    id = dto.id,
                    name = dto.name,
                    latitude = dto.latitude,
                    longitude = dto.longitude,
                    country = dto.country,
                    admin1 = dto.admin1,
                    elevation = dto.elevation,
                    population = dto.population,
                    featureCode = dto.featureCode,
                    countryCode = dto.countryCode.toIsoCountryCode()
                )
            } ?: emptyList()
            Result.Success(locations)
        } catch (e: Exception) {
            Result.Error(e.toAppError())
        }
    }

    suspend fun reverseGeocode(latitude: Double, longitude: Double): AppResult<Location> {
        return try {
            val key = ReverseGeocodeCache.keyFor(latitude, longitude)
            val nominatim = reverseCache.get(key)
                ?: nominatimApi.reverseGeocode(latitude, longitude)
                    .toLocation(fallbackLat = latitude, fallbackLng = longitude)
                    .also { reverseCache.put(key, it) }
            Result.Success(stabilizeReverseGeocode(nominatim))
        } catch (e: Exception) {
            Result.Error(e.toAppError())
        }
    }

    private suspend fun stabilizeReverseGeocode(nominatim: Location): Location {
        val cached = historyCollaborator.resolveCanonicalLocation(nominatim)
        if (cached.id != nominatim.id) {
            return cached.copy(countryCode = cached.countryCode ?: nominatim.countryCode)
        }
        val matched = matchForwardGeocode(nominatim)
        return matched?.copy(countryCode = matched.countryCode ?: nominatim.countryCode) ?: nominatim
    }

    private suspend fun matchForwardGeocode(nominatim: Location): Location? {
        val hits = when (val result = searchCity(nominatim.name)) {
            is Result.Success -> result.data
            is Result.Error -> return null
        }
        return LocationHistoryDeduper.nearestWithinProximity(
            latitude = nominatim.latitude,
            longitude = nominatim.longitude,
            candidates = hits,
            latOf = { it.latitude },
            lngOf = { it.longitude }
        )
    }

    private fun NominatimResponse.toLocation(fallbackLat: Double, fallbackLng: Double): Location {
        val address = address
        val placeName = listOfNotNull(
            address?.city,
            address?.town,
            address?.village,
            address?.municipality,
            name?.takeIf { it.isNotBlank() },
            address?.county
        ).firstOrNull()
            ?: displayName?.substringBefore(',')?.trim()
            ?: "Dropped pin"

        val lat = lat.toDoubleOrNull() ?: fallbackLat
        val lng = lon.toDoubleOrNull() ?: fallbackLng
        val syntheticId = -(1_000_000L + abs(placeId))

        return Location(
            id = syntheticId,
            name = placeName,
            latitude = lat,
            longitude = lng,
            country = address?.country,
            admin1 = address?.state,
            countryCode = address?.countryCode.toIsoCountryCode()
        )
    }

    private companion object {
        const val REVERSE_CACHE_SIZE = 64
    }
}

/**
 * Small thread-safe LRU of raw Nominatim answers keyed by coordinates rounded to
 * [KEY_DECIMALS] decimals (≈ 1.1 km of latitude): close enough that one city/town answer is
 * reused, while still distinguishing neighbouring places. Only the raw reverse result is cached;
 * the Room-based stabilisation runs on every call so it reflects the current history.
 */
internal class ReverseGeocodeCache(private val maxEntries: Int) {

    private val entries = object : LinkedHashMap<Pair<Long, Long>, Location>(maxEntries, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, Long>, Location>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: Pair<Long, Long>): Location? = entries[key]

    @Synchronized
    fun put(key: Pair<Long, Long>, value: Location) {
        entries[key] = value
    }

    @get:Synchronized
    val size: Int get() = entries.size

    companion object {
        const val KEY_DECIMALS = 2
        private const val SCALE = 100.0
        private const val LOAD_FACTOR = 0.75f

        /** Rounded lat/lon grid cell used as the cache key. */
        fun keyFor(latitude: Double, longitude: Double): Pair<Long, Long> =
            (latitude * SCALE).roundToLong() to (longitude * SCALE).roundToLong()
    }
}
