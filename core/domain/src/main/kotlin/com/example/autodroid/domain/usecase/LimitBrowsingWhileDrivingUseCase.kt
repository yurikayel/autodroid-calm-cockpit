package com.example.autodroid.domain.usecase

import com.example.autodroid.core.automotive.UxRestrictionsSnapshot
import com.example.autodroid.domain.model.RadioStation
import javax.inject.Inject

data class RadioBrowsing(
    val stations: List<RadioStation>,
    val hiddenCount: Int
) {
    val isRestricted: Boolean get() = hiddenCount > 0
}

/**
 * Mirrors UX_RESTRICTIONS_LIMIT_CONTENT: while moving or restricted, long lists are capped
 * using `CarUxRestrictions#getMaxCumulativeContentItems` when supplied, falling back to
 * [MAX_ITEMS_WHILE_DRIVING].
 */
class LimitBrowsingWhileDrivingUseCase @Inject constructor() {

    operator fun invoke(
        stations: List<RadioStation>,
        isDriving: Boolean,
        maxCumulativeContentItems: Int = UxRestrictionsSnapshot.UNLIMITED_CONTENT_ITEMS
    ): RadioBrowsing {
        if (!isDriving) return RadioBrowsing(stations, hiddenCount = 0)
        val cap = if (maxCumulativeContentItems >= 0) {
            maxCumulativeContentItems
        } else {
            MAX_ITEMS_WHILE_DRIVING
        }
        if (stations.size <= cap) return RadioBrowsing(stations, hiddenCount = 0)
        return RadioBrowsing(
            stations = stations.take(cap),
            hiddenCount = stations.size - cap
        )
    }

    companion object {
        const val MAX_ITEMS_WHILE_DRIVING = 4
    }
}
