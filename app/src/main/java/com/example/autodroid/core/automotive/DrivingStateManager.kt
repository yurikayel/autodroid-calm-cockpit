package com.example.autodroid.core.automotive

import com.example.autodroid.di.ApplicationScope
import com.example.autodroid.domain.repository.TelemetryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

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
 * Stand-in for CarUxRestrictionsManager: on a real head unit the platform decides when
 * the driving state is "moving" and which restrictions apply. Here it is derived from speed.
 *
 * Shared WhileSubscribed: when no screen observes driving state (app in background), the upstream
 * telemetry (fake ticker / CarPropertyManager callbacks) stops too. Every consumer collects
 * [isDriving]; nothing reads `.value` without a subscriber.
 */
@Singleton
class DrivingStateManager @Inject constructor(
    telemetryRepository: TelemetryRepository,
    @ApplicationScope scope: CoroutineScope,
    private val unknownSpeedPolicy: UnknownSpeedPolicy
) {
    private val unknownIsDriving = unknownSpeedPolicy == UnknownSpeedPolicy.TREAT_AS_DRIVING

    val isDriving: StateFlow<Boolean> = telemetryRepository.vehicleState
        .map { state -> state.speedKmh?.let { it > DRIVING_SPEED_THRESHOLD_KMH } ?: unknownIsDriving }
        .distinctUntilChanged()
        // Before the first reading the speed is unknown too, so start from the same policy.
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), unknownIsDriving)

    companion object {
        const val DRIVING_SPEED_THRESHOLD_KMH = 5f
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
