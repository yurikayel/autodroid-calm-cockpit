package com.example.autodroid.core.navigation.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class OsrmResponse(
    val code: String,
    val routes: List<OsrmRoute> = emptyList()
)

@Serializable
data class OsrmRoute(
    val distance: Double = 0.0,
    val duration: Double,
    val geometry: OsrmGeometry,
    val legs: List<OsrmLeg> = emptyList()
)

@Serializable
data class OsrmGeometry(
    val coordinates: List<List<Double>>
)

@Serializable
data class OsrmLeg(
    val steps: List<OsrmStep> = emptyList()
)

@Serializable
data class OsrmStep(
    val distance: Double = 0.0,
    val duration: Double = 0.0,
    val name: String = "",
    val maneuver: OsrmManeuver
)

@Serializable
data class OsrmManeuver(
    val type: String = "",
    val modifier: String? = null,
    /** [longitude, latitude] */
    val location: List<Double> = emptyList()
)
