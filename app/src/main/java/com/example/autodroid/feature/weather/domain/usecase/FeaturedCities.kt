package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.ScoringThresholds
import javax.inject.Inject
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Home-screen "top picks" subset of [HubCities].
 *
 * The Open-Meteo Geocoding API only supports *searching by name* — there is no discovery or
 * "browse popular cities" endpoint — so a hand-picked list is the pragmatic way to power a
 * suggestions feed. Overlapping cities reuse the hub synthetic id so a tap and a nearby
 * prefetch share one Room row. Coastal access is resolved at fetch time from the Marine API.
 */
class FeaturedCities @Inject constructor() {

    /** Featured subset of [HubCities]; ids are negative and unique by [Location.placeKey]. */
    val all: List<Location> get() = HubCities.featured

    /**
     * Returns up to [count] distinct featured cities, chosen randomly.
     *
     * Pure population weighting made mountain towns (Zermatt, Aspen, Chamonix) practically
     * unreachable, so each draw is stratified: with probability [MOUNTAIN_SHARE] it comes from the
     * mountain group (elevation ≥ [ScoringThresholds.SKI_ELEVATION_MOUNTAIN_MIN]), otherwise from
     * the remaining cities (an empty group falls back to the other). Within a group the weight is
     * √population, so big cities still surface more often without drowning small ones.
     */
    fun randomWeightedByPopulation(count: Int, random: Random = Random.Default): List<Location> {
        val pool = all.toMutableList()
        val selected = mutableListOf<Location>()
        repeat(minOf(count, pool.size)) {
            val mountain = pool.filter { isMountain(it) }
            val other = pool.filterNot { isMountain(it) }
            val group = when {
                mountain.isEmpty() -> other
                other.isEmpty() -> mountain
                random.nextDouble() < MOUNTAIN_SHARE -> mountain
                else -> other
            }
            val pick = pickWeighted(group, random)
            selected += pick
            pool -= pick
        }
        return selected
    }

    /** Roulette-wheel pick by √population; never throws on floating-point rounding. */
    private fun pickWeighted(group: List<Location>, random: Random): Location {
        val totalWeight = group.sumOf { weight(it) }
        var target = random.nextDouble(totalWeight)
        for (candidate in group) {
            target -= weight(candidate)
            if (target < 0.0) return candidate
        }
        return group.last()
    }

    private fun weight(location: Location): Double = sqrt((location.population ?: 1L).coerceAtLeast(1L).toDouble())

    private fun isMountain(location: Location): Boolean =
        (location.elevation ?: 0.0) >= ScoringThresholds.SKI_ELEVATION_MOUNTAIN_MIN

    private companion object {
        /** Chance that a draw comes from the mountain group. */
        const val MOUNTAIN_SHARE = 0.3
    }
}
