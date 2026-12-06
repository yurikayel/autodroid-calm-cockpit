package com.example.autodroid.core.navigation.data.repository

import com.example.autodroid.core.navigation.NavCoordinate
import com.example.autodroid.core.navigation.Route
import com.example.autodroid.core.navigation.RouteResult
import com.example.autodroid.core.navigation.RouteStep
import com.example.autodroid.core.navigation.data.remote.OsrmApi
import com.example.autodroid.core.navigation.data.remote.dto.OsrmStep
import com.example.autodroid.core.navigation.domain.repository.NavigationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

@Singleton
class NavigationRepositoryImpl @Inject constructor(
    private val api: OsrmApi
) : NavigationRepository {

    override suspend fun fetchRoute(
        originName: String, originLon: Double, originLat: Double,
        destName: String, destLon: Double, destLat: Double
    ): RouteResult {
        return try {
            val coords = "$originLon,$originLat;$destLon,$destLat"
            val response = api.getRoute(coords)
            if (response.code == "NoRoute") return RouteResult.NoRoute
            if (response.code != "Ok") return RouteResult.ServerError(httpCode = null, osrmCode = response.code)

            val firstRoute = response.routes.firstOrNull() ?: return RouteResult.NoRoute
            val geometry = firstRoute.geometry.coordinates
            if (geometry.isEmpty()) return RouteResult.ParseError(IllegalStateException("Route has no geometry"))
            if (geometry.any { it.size < 2 }) {
                return RouteResult.ParseError(IllegalStateException("Malformed coordinate in route geometry"))
            }

            Route(
                originName = originName,
                destinationName = destName,
                polyline = downsamplePolyline(geometry),
                estimatedDuration = firstRoute.duration.seconds,
                distanceMeters = firstRoute.distance,
                steps = firstRoute.legs.flatMap { it.steps }.mapNotNull(::toRouteStep)
            ).let { RouteResult.Success(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            httpFailure(e)
        } catch (e: IOException) {
            RouteResult.NetworkError(e)
        } catch (e: SerializationException) {
            RouteResult.ParseError(e)
        } catch (e: IllegalArgumentException) {
            RouteResult.ParseError(e)
        } catch (e: Exception) {
            RouteResult.Unknown(e)
        }
    }

    /** OSRM answers 400 with `{"code":"NoRoute"}` for unroutable pairs; other codes are server errors. */
    private fun httpFailure(e: HttpException): RouteResult {
        val osrmCode = try {
            val body = e.response()?.errorBody()?.string().orEmpty()
            (Json.parseToJsonElement(body) as? JsonObject)?.get("code")?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
        return if (osrmCode == "NoRoute") RouteResult.NoRoute
        else RouteResult.ServerError(httpCode = e.code(), osrmCode = osrmCode)
    }

    private fun toRouteStep(step: OsrmStep): RouteStep? {
        val loc = step.maneuver.location
        if (loc.size < 2) return null
        return RouteStep(
            instruction = instructionText(step),
            distanceMeters = step.distance,
            durationSeconds = step.duration,
            maneuverType = step.maneuver.type,
            maneuverModifier = step.maneuver.modifier,
            streetName = step.name,
            location = NavCoordinate(latitude = loc[1], longitude = loc[0])
        )
    }

    private fun instructionText(step: OsrmStep): String {
        val street = step.name.takeIf { it.isNotBlank() }
        val modifier = step.maneuver.modifier?.replace('_', ' ')
        val onto = street?.let { " onto $it" }.orEmpty()
        return when (step.maneuver.type) {
            "depart" -> "Head ${modifier ?: "out"}${street?.let { " on $it" }.orEmpty()}"
            "arrive" -> "Arrive at your destination"
            "turn", "end of road", "fork", "ramp", "off ramp", "on ramp" ->
                "Turn ${modifier ?: "ahead"}$onto"
            "roundabout", "rotary", "roundabout turn" -> "Enter the roundabout$onto"
            "merge" -> "Merge${modifier?.let { " $it" }.orEmpty()}$onto"
            "new name", "continue" -> "Continue${street?.let { " on $it" }.orEmpty()}"
            else -> "Continue${modifier?.let { " $it" }.orEmpty()}$onto"
        }
    }

    internal companion object {
        const val MAX_POINTS = 100

        /** Returns at most [MAX_POINTS] points, always including the first and last. */
        fun downsamplePolyline(geometry: List<List<Double>>): List<NavCoordinate> {
            val n = geometry.size
            val indices = if (n <= MAX_POINTS) {
                geometry.indices.toList()
            } else {
                (0 until MAX_POINTS).map { k -> (k * (n - 1).toDouble() / (MAX_POINTS - 1)).roundToInt() }
            }
            return indices.map { NavCoordinate(longitude = geometry[it][0], latitude = geometry[it][1]) }
        }
    }
}
