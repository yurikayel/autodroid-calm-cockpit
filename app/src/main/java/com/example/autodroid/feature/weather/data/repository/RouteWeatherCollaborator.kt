package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.core.navigation.NavCoordinate
import com.example.autodroid.core.navigation.Route
import com.example.autodroid.feature.weather.domain.model.AppError
import com.example.autodroid.feature.weather.domain.model.AppResult
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.model.RouteWeatherForecast
import com.example.autodroid.feature.weather.domain.model.RouteWeatherPoint
import com.example.autodroid.feature.weather.domain.model.WeatherForecast
import com.example.autodroid.feature.weather.domain.util.CrashReporter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * Builds origin/destination weather for a navigation route.
 *
 * The domain contract ([com.example.autodroid.feature.weather.domain.repository.WeatherRepository.getRouteWeather])
 * is `Flow<RouteWeatherForecast?>`, so a failure can only surface as `null`. The cause is
 * therefore reported through [CrashReporter] instead of being silently dropped.
 */
class RouteWeatherCollaborator @Inject constructor(
    private val forecastCollaborator: WeatherForecastCollaborator,
    private val crashReporter: CrashReporter
) {
    fun getRouteWeather(route: Route): Flow<RouteWeatherForecast?> = flow {
        emit(null)
        val origin = route.polyline.firstOrNull() ?: return@flow
        val dest = route.polyline.lastOrNull() ?: return@flow

        val originLoc = buildRouteLocation(ROUTE_ORIGIN_ID, route.originName, origin)
        val destLoc = buildRouteLocation(ROUTE_DEST_ID, route.destinationName, dest)

        val (originResult, destResult) = coroutineScope {
            val o = async { forecastCollaborator.getForecastRemote(originLoc) }
            val d = async { forecastCollaborator.getForecastRemote(destLoc) }
            o.await() to d.await()
        }

        val forecast = buildRouteForecast(route, originLoc, destLoc, originResult, destResult)
        emit(forecast)
    }

    private fun buildRouteLocation(
        id: Long, name: String, coord: NavCoordinate
    ): Location = Location(
        id = id, name = name,
        latitude = coord.latitude, longitude = coord.longitude,
        country = null, admin1 = null
    )

    private fun buildRouteForecast(
        route: Route,
        originLoc: Location, destLoc: Location,
        originResult: AppResult<WeatherForecast>, destResult: AppResult<WeatherForecast>
    ): RouteWeatherForecast? {
        if (originResult is Result.Error) return reportFailure("origin", originResult.error)
        if (destResult is Result.Error) return reportFailure("destination", destResult.error)
        val originDay = (originResult as Result.Success).data.dailyForecasts.firstOrNull()
            ?: return reportFailure("origin", AppError.ApiError.NotFound)
        val destDay = (destResult as Result.Success).data.dailyForecasts.firstOrNull()
            ?: return reportFailure("destination", AppError.ApiError.NotFound)

        return RouteWeatherForecast(
            origin = originLoc,
            destination = destLoc,
            points = listOf(
                RouteWeatherPoint(route.polyline.first(), 0, originDay),
                RouteWeatherPoint(route.polyline.last(), route.estimatedDuration.inWholeMinutes.toInt(), destDay)
            )
        )
    }

    private fun reportFailure(endpoint: String, error: AppError): RouteWeatherForecast? {
        crashReporter.recordException(
            RouteWeatherException(endpoint, error),
            "Route weather unavailable for $endpoint"
        )
        return null
    }

    companion object {
        const val ROUTE_ORIGIN_ID = -9001L
        const val ROUTE_DEST_ID = -9002L
    }
}

/** Carries the [AppError] behind a route-weather `null` into crash/log reporting. */
internal class RouteWeatherException(endpoint: String, val error: AppError) :
    RuntimeException("Route $endpoint forecast failed: $error")
