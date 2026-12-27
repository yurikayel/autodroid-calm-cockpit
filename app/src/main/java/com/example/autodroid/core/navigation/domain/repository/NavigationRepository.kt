package com.example.autodroid.core.navigation.domain.repository

import com.example.autodroid.core.navigation.Route
import com.example.autodroid.core.navigation.RouteResult

interface NavigationRepository {
    /** Fetches a route, distinguishing "no route" from network, server and parse failures. */
    suspend fun fetchRoute(
        originName: String, originLon: Double, originLat: Double,
        destName: String, destLon: Double, destLat: Double
    ): RouteResult

    /** Convenience wrapper: the route on success, `null` for any failure. Prefer [fetchRoute]. */
    suspend fun getRoute(
        originName: String, originLon: Double, originLat: Double,
        destName: String, destLon: Double, destLat: Double
    ): Route? = (fetchRoute(originName, originLon, originLat, destName, destLon, destLat)
        as? RouteResult.Success)?.route
}
