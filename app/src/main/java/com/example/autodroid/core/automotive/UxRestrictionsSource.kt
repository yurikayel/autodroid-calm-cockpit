package com.example.autodroid.core.automotive

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Snapshot of platform UX restrictions relevant to cockpit driving safety.
 * Mirrors `android.car.drivingstate.CarUxRestrictions` without referencing `android.car` types.
 */
data class UxRestrictionsSnapshot(
    val requiresDistractionOptimization: Boolean,
    val noKeyboard: Boolean = false,
    val maxCumulativeContentItems: Int = UNLIMITED_CONTENT_ITEMS
) {
    companion object {
        const val UNLIMITED_CONTENT_ITEMS = -1
    }
}

/**
 * Seam over `CarUxRestrictionsManager` so [DrivingStateManager] stays pure JVM and testable.
 *
 * [observe] emits a [UxRestrictionsSnapshot] whenever platform restrictions change, or `null`
 * when `android.car` / `CarUxRestrictionsManager` is unavailable (phone emulator, missing
 * library, car service disconnected, or permission/runtime failure). It must never throw for
 * those failure modes.
 */
interface UxRestrictionsSource {
    fun observe(): Flow<UxRestrictionsSnapshot?>
}

/** Default no-op source for unit tests and non-automotive environments without a bound bridge. */
object UnavailableUxRestrictionsSource : UxRestrictionsSource {
    override fun observe(): Flow<UxRestrictionsSnapshot?> = flowOf(null)
}
