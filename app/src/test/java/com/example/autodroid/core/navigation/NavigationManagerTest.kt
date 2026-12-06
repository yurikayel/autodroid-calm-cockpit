package com.example.autodroid.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class NavigationManagerTest {

    private fun step(type: String, lat: Double, lon: Double, dist: Double = 500.0) = RouteStep(
        instruction = "$type at $lat", distanceMeters = dist, durationSeconds = 10.0,
        maneuverType = type, maneuverModifier = null, streetName = "", location = NavCoordinate(lat, lon)
    )

    private val route = Route(
        "A", "B", listOf(NavCoordinate(0.0, 0.0)), 10.minutes, 3000.0,
        steps = listOf(
            step("depart", 0.0, 0.0, 800.0),
            step("turn", 0.01, 0.0, 1200.0),
            step("turn", 0.02, 0.0, 1000.0),
            step("arrive", 0.03, 0.0, 0.0),
        )
    )

    @Test
    fun `start exposes first real maneuver and stop clears`() {
        val m = NavigationManager()
        m.startNavigation(route)
        assertEquals(NavigationState.NAVIGATING, m.navState.value)
        assertEquals(route.steps[1], m.nextManeuver.value!!.step)
        assertEquals(800.0, m.nextManeuver.value!!.distanceMeters, 0.0)

        m.stopNavigation()
        assertEquals(NavigationState.IDLE, m.navState.value)
        assertNull(m.activeRoute.value)
        assertNull(m.nextManeuver.value)
    }

    @Test
    fun `location updates refresh distance and advance past reached maneuvers`() {
        val m = NavigationManager()
        m.startNavigation(route)

        m.updateLocation(NavCoordinate(0.005, 0.0)) // ~556 m from first turn
        assertEquals(route.steps[1], m.nextManeuver.value!!.step)
        assertTrue(m.nextManeuver.value!!.distanceMeters in 500.0..600.0)

        m.updateLocation(NavCoordinate(0.01, 0.0)) // at the first turn
        assertEquals(route.steps[2], m.nextManeuver.value!!.step)
    }

    @Test
    fun `route without steps has no maneuver and updateLocation is safe`() {
        val m = NavigationManager()
        m.updateLocation(NavCoordinate(0.0, 0.0)) // idle: ignored
        m.startNavigation(route.copy(steps = emptyList()))
        m.updateLocation(NavCoordinate(0.0, 0.0))
        assertNull(m.nextManeuver.value)
    }

    @Test
    fun `advances when the fix is already past the maneuver and closer to the next one`() {
        val m = NavigationManager()
        m.startNavigation(route)
        m.updateLocation(NavCoordinate(0.016, 0.0)) // overshot turn 1 (0.01), closer to turn 2 (0.02)
        assertEquals(route.steps[2], m.nextManeuver.value!!.step)
    }

    @Test
    fun `never advances past the arrive step`() {
        val m = NavigationManager()
        m.startNavigation(route)
        listOf(0.01, 0.02, 0.03, 0.03).forEach { m.updateLocation(NavCoordinate(it, 0.0)) }
        assertEquals("arrive", m.nextManeuver.value!!.step.maneuverType)
    }
}
