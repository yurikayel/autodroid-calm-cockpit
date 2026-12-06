package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.local.entity.LocationEntity
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Decides when two rows describe the same city under different IDs
 * (e.g. GeoNames search id vs Nominatim reverse-geocode synthetic id vs catalog seed id).
 *
 * Rules, in order:
 * 1. Same Room id → same city.
 * 2. Two **different positive** ids are distinct GeoNames / Open-Meteo entities → never merged,
 *    however close (neighbouring towns, a suburb next to its city).
 * 3. Two **different curated** ids (hub `-101…`, catalog `-200_000…`) with **different names** are
 *    distinct seeds → never merged by proximity (Reykjavík / Kópavogur / Hafnarfjörður sit
 *    4–5 km apart). Same-name curated seeds (hub Lisbon vs catalog Lisbon) still merge.
 * 4. Coordinates within [PROXIMITY_DEGREES] on both axes → same city (Nominatim vs GeoNames pin).
 * 5. Same normalized name+country **and** within [NAME_MATCH_MAX_KM] → same city. The distance
 *    guard stops homonyms (Springfield IL vs Springfield MO, Portland ME vs OR, San José CR
 *    cities…) from sharing an id and overwriting each other's forecasts.
 *
 * Input to [collapse] is expected newest-first ([LocationEntity.lastViewedAt] DESC). The first
 * (most recently viewed) row in each duplicate group is kept.
 */
internal object LocationHistoryDeduper {

    /** ≈ 5.5 km of latitude: the spread between a GeoNames centroid and a Nominatim pin. */
    const val PROXIMITY_DEGREES = 0.05

    /**
     * Max great-circle distance for a name+country match. Seeds for one city (featured list,
     * catalog, GeoNames) disagree by a few km at most (centroid vs city hall); real homonyms
     * inside one country are almost always ≥ 50 km apart. 25 km keeps a safe margin both ways.
     */
    const val NAME_MATCH_MAX_KM = 25.0

    private const val EARTH_RADIUS_KM = 6371.0

    /** Drops later rows that match an earlier city (see class rules). */
    fun collapse(entities: List<LocationEntity>): List<LocationEntity> {
        if (entities.size <= 1) return entities
        val kept = mutableListOf<LocationEntity>()
        for (entity in entities) {
            if (kept.none { isSameCity(it, entity) }) {
                kept.add(entity)
            }
        }
        return kept
    }

    /** True when [a] and [b] are the same city under the class rules. */
    fun isSameCity(a: LocationEntity, b: LocationEntity): Boolean {
        return isSamePlace(
            idA = a.id, latA = a.latitude, lngA = a.longitude, nameA = a.name, countryA = a.country,
            idB = b.id, latB = b.latitude, lngB = b.longitude, nameB = b.name, countryB = b.country
        )
    }

    /** Field-level variant of [isSameCity] so domain locations can be compared to Room rows. */
    @Suppress("LongParameterList")
    fun isSamePlace(
        idA: Long, latA: Double, lngA: Double, nameA: String, countryA: String?,
        idB: Long, latB: Double, lngB: Double, nameB: String, countryB: String?
    ): Boolean {
        if (idA == idB) return true
        if (areDistinctAuthoritativeIds(idA, idB)) return false
        if (areDistinctCuratedSeeds(idA, nameA, idB, nameB)) return false
        if (withinProximity(latA, lngA, latB, lngB)) return true
        return sameNormalizedNameCountry(nameA, countryA, nameB, countryB) &&
            distanceKm(latA, lngA, latB, lngB) <= NAME_MATCH_MAX_KM
    }

    /** Two different positive ids come from GeoNames / Open-Meteo and name different places. */
    fun areDistinctAuthoritativeIds(idA: Long, idB: Long): Boolean =
        idA > 0L && idB > 0L && idA != idB

    /**
     * Two different curated ids (hub / catalog, i.e. negative but not Nominatim) whose names
     * differ: both come from hand-made lists where each entry is a separate city, so being close
     * (a capital and its suburbs) is not evidence they are the same place.
     */
    fun areDistinctCuratedSeeds(idA: Long, nameA: String, idB: Long, nameB: String): Boolean =
        idA != idB && isCuratedId(idA) && isCuratedId(idB) &&
            !nameA.trim().equals(nameB.trim(), ignoreCase = true)

    /** Hub (`-101…`) and catalog (`-200_000…`) ids; Nominatim stubs are `≤ -1_000_000`. */
    fun isCuratedId(id: Long): Boolean = id < 0L && id > NOMINATIM_ID_CEILING

    /** Nominatim synthetic ids are `-(1_000_000 + placeId)`, see `WeatherGeocodingCollaborator`. */
    const val NOMINATIM_ID_CEILING = -1_000_000L

    /**
     * Closest [candidates] within [PROXIMITY_DEGREES] of [latitude]/[longitude], or null.
     * Used to replace a Nominatim synthetic id with an Open-Meteo / GeoNames search id.
     */
    fun <T> nearestWithinProximity(
        latitude: Double,
        longitude: Double,
        candidates: List<T>,
        latOf: (T) -> Double,
        lngOf: (T) -> Double
    ): T? {
        return candidates
            .filter { withinProximity(latitude, longitude, latOf(it), lngOf(it)) }
            .minByOrNull { candidate -> distanceKm(latitude, longitude, latOf(candidate), lngOf(candidate)) }
    }

    /** True when both points sit within [delta] degrees on both axes. */
    fun withinProximity(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double,
        delta: Double = PROXIMITY_DEGREES
    ): Boolean {
        return abs(lat1 - lat2) <= delta && abs(lng1 - lng2) <= delta
    }

    /** Case-insensitive name+country match, ignoring blank names. */
    fun sameNormalizedNameCountry(a: LocationEntity, b: LocationEntity): Boolean =
        sameNormalizedNameCountry(a.name, a.country, b.name, b.country)

    /** Case-insensitive name+country match on raw fields, ignoring blank names. */
    fun sameNormalizedNameCountry(nameA: String, countryA: String?, nameB: String, countryB: String?): Boolean {
        val a = nameA.trim()
        if (a.isEmpty() || !a.equals(nameB.trim(), ignoreCase = true)) return false
        return countryA.orEmpty().trim().equals(countryB.orEmpty().trim(), ignoreCase = true)
    }

    /** Great-circle distance in kilometres between two WGS84 points. */
    fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return EARTH_RADIUS_KM * 2 * atan2(sqrt(h), sqrt(1 - h))
    }
}
