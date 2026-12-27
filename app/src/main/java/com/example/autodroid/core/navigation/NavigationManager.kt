package com.example.autodroid.core.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.Duration

data class NavCoordinate(val latitude: Double, val longitude: Double)

/** One turn-by-turn step. [location] is where the maneuver happens; [distanceMeters] is the step's length. */
data class RouteStep(
    val instruction: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    /** OSRM maneuver type, e.g. "turn", "arrive", "roundabout" (for localisation/icons). */
    val maneuverType: String,
    /** OSRM modifier, e.g. "left", "slight right", or null. */
    val maneuverModifier: String?,
    val streetName: String,
    val location: NavCoordinate
)

data class Route(
    val originName: String,
    val destinationName: String,
    val polyline: List<NavCoordinate>,
    val estimatedDuration: Duration,
    val distanceMeters: Double = 0.0,
    val steps: List<RouteStep> = emptyList()
)

/** Outcome of a route request; lets callers tell "no route" apart from connectivity or parsing problems. */
sealed interface RouteResult {
    data class Success(val route: Route) : RouteResult
    data object NoRoute : RouteResult
    data class NetworkError(val cause: Throwable) : RouteResult

    /** Non-success HTTP status ([httpCode]) or OSRM error code ([osrmCode]) other than NoRoute. */
    data class ServerError(val httpCode: Int?, val osrmCode: String?) : RouteResult
    data class ParseError(val cause: Throwable) : RouteResult
    data class Unknown(val cause: Throwable) : RouteResult
}

/** The upcoming maneuver and how far away it is. */
data class NextManeuver(
    val step: RouteStep,
    /** Meters until [RouteStep.location]; from the last [NavigationManager.updateLocation] if available. */
    val distanceMeters: Double
) {
    val instruction: String get() = step.instruction
}

enum class NavigationState {
    IDLE,
    NAVIGATING
}

/**
 * Holds the active route. UI contract:
 *  - [navState] is NAVIGATING between [startNavigation] and [stopNavigation].
 *  - [activeRoute] is the route (null when idle).
 *  - [nextManeuver] is the upcoming turn (null when idle or the route has no steps). Feed GPS fixes to
 *    [updateLocation] to keep its distance fresh and advance it as maneuvers are passed; without fixes
 *    it stays on the first maneuver with the step length as distance.
 *  - [stopNavigation] clears everything.
 */
@Singleton
class NavigationManager @Inject constructor() {
    private val _navState = MutableStateFlow(NavigationState.IDLE)
    val navState: StateFlow<NavigationState> = _navState.asStateFlow()

    private val _activeRoute = MutableStateFlow<Route?>(null)
    val activeRoute: StateFlow<Route?> = _activeRoute.asStateFlow()

    private val _nextManeuver = MutableStateFlow<NextManeuver?>(null)
    val nextManeuver: StateFlow<NextManeuver?> = _nextManeuver.asStateFlow()

    private var stepIndex = 0
    private var lastLocation: NavCoordinate? = null

    @Synchronized
    fun startNavigation(route: Route) {
        _activeRoute.value = route
        _navState.value = NavigationState.NAVIGATING
        stepIndex = if (route.steps.size > 1) 1 else 0 // step 0 is "depart"
        lastLocation = null
        publishManeuver()
    }

    @Synchronized
    fun stopNavigation() {
        _activeRoute.value = null
        _navState.value = NavigationState.IDLE
        _nextManeuver.value = null
        stepIndex = 0
        lastLocation = null
    }

    /** Updates distance to the next maneuver and advances past maneuvers within [REACHED_METERS]. */
    @Synchronized
    fun updateLocation(location: NavCoordinate) {
        val route = _activeRoute.value ?: return
        lastLocation = location
        while (stepIndex < route.steps.lastIndex) {
            val toCurrent = distanceMeters(location, route.steps[stepIndex].location)
            val toNext = distanceMeters(location, route.steps[stepIndex + 1].location)
            // Passed it: within the reach radius, or the fix is already closer to the following maneuver.
            if (toCurrent <= REACHED_METERS || toNext < toCurrent) stepIndex++ else break
        }
        publishManeuver()
    }

    private fun publishManeuver() {
        val route = _activeRoute.value
        val step = route?.steps?.getOrNull(stepIndex)
        _nextManeuver.value = step?.let {
            val here = lastLocation
            val distance = if (here != null) {
                distanceMeters(here, it.location)
            } else {
                route.steps.getOrNull(stepIndex - 1)?.distanceMeters ?: it.distanceMeters
            }
            NextManeuver(it, distance)
        }
    }

    private fun distanceMeters(a: NavCoordinate, b: NavCoordinate): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }

    private companion object {
        const val REACHED_METERS = 30.0
    }
}
