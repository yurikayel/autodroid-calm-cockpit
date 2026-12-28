package com.example.autodroid.core.automotive

import com.example.autodroid.di.ApplicationScope
import com.example.autodroid.domain.repository.TelemetryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Combines platform UX restrictions ([UxRestrictionsSource], backed by `CarUxRestrictionsManager`
 * on AAOS) with vehicle speed and [UnknownSpeedPolicy].
 *
 * Fail-closed: delegates decision rules to [DrivingSafetyPolicy] in `:core:car` so
 * `requiresDistractionOptimization == true` forces driving mode even at 0 km/h, and platform gaps
 * never relax safety restrictions.
 *
 * Shared `WhileSubscribed`: when no screen observes driving state (app in background), both
 * upstream telemetry and the `CarUxRestrictionsManager` listener stop after [STOP_TIMEOUT_MS].
 * Every consumer collects [isDriving] or [uxRestrictions]; nothing reads `.value` without a subscriber.
 */
@Singleton
class DrivingStateManager @Inject constructor(
    telemetryRepository: TelemetryRepository,
    @ApplicationScope scope: CoroutineScope,
    private val unknownSpeedPolicy: UnknownSpeedPolicy,
    uxRestrictionsSource: UxRestrictionsSource = UnavailableUxRestrictionsSource
) {
    private val unknownIsDriving = unknownSpeedPolicy == UnknownSpeedPolicy.TREAT_AS_DRIVING

    private val platformRestrictions: StateFlow<UxRestrictionsSnapshot?> =
        uxRestrictionsSource.observe()
            .distinctUntilChanged()
            // Downstream flows already apply STOP_TIMEOUT_MS, so stop immediately once both go idle.
            .stateIn(scope, SharingStarted.WhileSubscribed(0L), null)

    /** Latest platform UX restrictions (unrestricted defaults when unavailable). */
    val uxRestrictions: StateFlow<UxRestrictionsSnapshot> = platformRestrictions
        .map { it ?: UNRESTRICTED_SNAPSHOT }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UNRESTRICTED_SNAPSHOT)

    val isDriving: StateFlow<Boolean> = combine(
        telemetryRepository.vehicleState,
        platformRestrictions
    ) { state, restrictions ->
        resolveIsDriving(state.speedKmh, restrictions, unknownIsDriving)
    }
        .distinctUntilChanged()
        // Before the first reading the speed is unknown too, so start from the same policy.
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), unknownIsDriving)

    companion object {
        const val DRIVING_SPEED_THRESHOLD_KMH = DrivingSafetyPolicy.DRIVING_SPEED_THRESHOLD_KMH
        private const val STOP_TIMEOUT_MS = 5_000L
        private val UNRESTRICTED_SNAPSHOT = DrivingSafetyPolicy.UNRESTRICTED_SNAPSHOT

        internal fun resolveIsDriving(
            speedKmh: Float?,
            restrictions: UxRestrictionsSnapshot?,
            unknownIsDriving: Boolean
        ): Boolean = DrivingSafetyPolicy.resolveIsDriving(speedKmh, restrictions, unknownIsDriving)
    }
}
