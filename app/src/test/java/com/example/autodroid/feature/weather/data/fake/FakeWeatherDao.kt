package com.example.autodroid.feature.weather.data.fake

import com.example.autodroid.feature.weather.data.local.WeatherTransactionRunner
import com.example.autodroid.feature.weather.data.local.dao.WeatherDao
import com.example.autodroid.feature.weather.data.local.entity.DailyForecastEntity
import com.example.autodroid.feature.weather.data.local.entity.LocationEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlin.math.abs

/**
 * In-memory [WeatherDao] mirroring the Room queries closely enough for collaborator tests.
 * The `@Transaction` default methods of [WeatherDao] are inherited unchanged.
 */
class FakeWeatherDao : WeatherDao {

    private val locations = MutableStateFlow<Map<Long, LocationEntity>>(emptyMap())
    private val forecasts = MutableStateFlow<Map<Long, List<DailyForecastEntity>>>(emptyMap())

    /** Snapshot of every stored row, for assertions. */
    val allLocations: List<LocationEntity> get() = locations.value.values.toList()

    override suspend fun insertLocation(location: LocationEntity) {
        locations.value = locations.value + (location.id to location)
    }

    override suspend fun insertDailyForecasts(forecasts: List<DailyForecastEntity>) {
        val current = this.forecasts.value.toMutableMap()
        forecasts.groupBy { it.locationId }.forEach { (id, days) ->
            val merged = (current[id].orEmpty().associateBy { it.date } + days.associateBy { it.date })
            current[id] = merged.values.sortedBy { it.date }
        }
        this.forecasts.value = current
    }

    override fun getLocationFlow(locationId: Long): Flow<LocationEntity?> =
        locations.map { it[locationId] }

    override fun getDailyForecastsFlow(locationId: Long): Flow<List<DailyForecastEntity>> =
        forecasts.map { it[locationId].orEmpty() }

    override suspend fun getDailyForecasts(locationId: Long): List<DailyForecastEntity> =
        forecasts.value[locationId].orEmpty()

    override suspend fun getLocation(locationId: Long): LocationEntity? = locations.value[locationId]

    override suspend fun getAllLocations(): List<LocationEntity> =
        locations.value.values.sortedByDescending { it.lastUpdated }

    override fun getAllLocationsFlow(): Flow<List<LocationEntity>> =
        locations.map { map -> map.values.sortedByDescending { it.lastUpdated } }

    override suspend fun deleteForecastsForLocation(locationId: Long) {
        forecasts.value = forecasts.value - locationId
    }

    override suspend fun deleteLocation(locationId: Long) {
        locations.value = locations.value - locationId
    }

    override suspend fun getLocationCount(): Int = locations.value.size

    override suspend fun getUnviewedOldestIds(count: Int): List<Long> =
        locations.value.values.filter { it.lastViewedAt == 0L }.sortedBy { it.lastUpdated }.take(count).map { it.id }

    override suspend fun getOldestLocationIds(count: Int): List<Long> =
        locations.value.values.sortedBy { it.lastUpdated }.take(count).map { it.id }

    override suspend fun getLeastRecentlyViewedIds(count: Int): List<Long> =
        locations.value.values.filter { it.lastViewedAt > 0L }.sortedBy { it.lastViewedAt }.take(count).map { it.id }

    override fun getRecentLocationsFlow(limit: Int): Flow<List<LocationEntity>> =
        locations.map { map ->
            map.values.filter { it.lastViewedAt > 0L }.sortedByDescending { it.lastViewedAt }.take(limit)
        }

    override suspend fun updateLastViewedAt(locationId: Long, timestamp: Long) {
        update(locationId) { it.copy(lastViewedAt = timestamp) }
    }

    override suspend fun updateCountryCode(locationId: Long, countryCode: String) {
        update(locationId) { it.copy(countryCode = countryCode) }
    }

    override suspend fun updatePlaceImage(locationId: Long, imageUrl: String?, timestamp: Long) {
        update(locationId) { it.copy(imageUrl = imageUrl, placeMetadataUpdatedAt = timestamp) }
    }

    override suspend fun findLocationsNear(latitude: Double, longitude: Double, delta: Double): List<LocationEntity> =
        locations.value.values.filter { abs(it.latitude - latitude) <= delta && abs(it.longitude - longitude) <= delta }

    override suspend fun findLocationsByNameAndCountry(name: String, country: String): List<LocationEntity> =
        locations.value.values.filter {
            it.name.equals(name, ignoreCase = true) && it.country.equals(country, ignoreCase = true)
        }

    private fun update(id: Long, transform: (LocationEntity) -> LocationEntity) {
        val row = locations.value[id] ?: return
        locations.value = locations.value + (id to transform(row))
    }
}

/** Pass-through transaction runner: the fake DAO is single-threaded under `runTest`. */
object DirectTransactionRunner : WeatherTransactionRunner {
    override suspend fun <T> inTransaction(block: suspend () -> T): T = block()
}

/** Minimal [LocationEntity] builder for tests. */
fun locationEntity(
    id: Long,
    name: String = "City$id",
    latitude: Double = 0.0,
    longitude: Double = 0.0,
    country: String = "Testland",
    lastUpdated: Long = 0L,
    lastViewedAt: Long = 0L,
    countryCode: String? = null
) = LocationEntity(
    id = id,
    name = name,
    latitude = latitude,
    longitude = longitude,
    country = country,
    admin1 = null,
    lastUpdated = lastUpdated,
    lastViewedAt = lastViewedAt,
    countryCode = countryCode
)
