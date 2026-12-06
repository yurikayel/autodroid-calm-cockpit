package com.example.autodroid.core.navigation.data.remote

import com.example.autodroid.core.navigation.data.remote.dto.OsrmResponse
import retrofit2.http.GET
import retrofit2.http.Path

interface OsrmApi {
    /**
     * [coordinates] is `lon,lat;lon,lat`, passed through verbatim (`encoded = true`) so the `;` and `,`
     * separators OSRM expects are never percent-encoded.
     */
    @GET("route/v1/driving/{coordinates}?overview=full&geometries=geojson&steps=true")
    suspend fun getRoute(
        @Path(value = "coordinates", encoded = true) coordinates: String
    ): OsrmResponse
}
