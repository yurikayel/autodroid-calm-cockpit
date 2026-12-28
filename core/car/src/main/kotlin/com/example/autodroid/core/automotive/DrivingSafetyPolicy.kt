package com.example.autodroid.core.automotive

/**
 * What an unknown speed means. Unknown covers: no permission, an unsupported property, the car
 * service being unreachable, and no event received yet.
 */
enum class UnknownSpeedPolicy {
    /** Fail closed: restrict as if moving. Used on head units and whenever real car telemetry is the source. */
    TREAT_AS_DRIVING,

    /** Demo only: the simulated drive cycle on a phone/emulator, where nothing is safety relevant. */
    TREAT_AS_PARKED;

    companion object {
        /** Only the fake source on a non-automotive device may fail open. */
        fun select(isAutomotiveDevice: Boolean, usesCarTelemetry: Boolean): UnknownSpeedPolicy =
            if (isAutomotiveDevice || usesCarTelemetry) TREAT_AS_DRIVING else TREAT_AS_PARKED
    }
}

/**
 * Pure-JVM driving-safety rules shared by the cockpit runtime and unit tests without any
 * Android or `android.car` dependency.
 */
object DrivingSafetyPolicy {
    const val DRIVING_SPEED_THRESHOLD_KMH = 5f
    val UNRESTRICTED_SNAPSHOT = UxRestrictionsSnapshot(requiresDistractionOptimization = false)

    /**
     * Resolves whether driving restrictions apply.
     *
     * Fail-closed: [UxRestrictionsSnapshot.requiresDistractionOptimization] forces driving mode
     * even at 0 km/h. When restrictions are unavailable (`null`) or unrestricted, non-null finite
     * non-negative speeds use [DRIVING_SPEED_THRESHOLD_KMH]; `null`, non-finite (`NaN`, `±Inf`),
     * and negative speeds are treated as unknown and obey [unknownIsDriving].
     */
    fun resolveIsDriving(
        speedKmh: Float?,
        restrictions: UxRestrictionsSnapshot?,
        unknownIsDriving: Boolean
    ): Boolean {
        val restricted = restrictions?.requiresDistractionOptimization == true
        val speedIsDriving = if (speedKmh != null && speedKmh.isFinite() && speedKmh >= 0f) {
            speedKmh > DRIVING_SPEED_THRESHOLD_KMH
        } else {
            unknownIsDriving
        }
        return restricted || speedIsDriving
    }
}
