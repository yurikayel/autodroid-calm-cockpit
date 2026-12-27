package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.feature.weather.data.remote.dto.NominatimResponse
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Nominatim reverse geocoding (OpenStreetMap).
 *
 * Used when the user taps the map: Open-Meteo Geocoding has no reverse endpoint.
 * The shared client's [com.example.autodroid.core.network.UserAgentInterceptor] sends a descriptive User-Agent per
 * [Nominatim usage policy](https://operations.osmfoundation.org/policies/nominatim/).
 */
interface NominatimApi {
    /**
     * Resolves a map tap (or GPS fix) to an OSM place at [latitude]/[longitude].
     * [zoom] 10 prefers city-scale results.
     */
    @GET("reverse")
    suspend fun reverseGeocode(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("zoom") zoom: Int = 10
    ): NominatimResponse

    companion object {
        const val BASE_URL = "https://nominatim.openstreetmap.org/"
    }
}

