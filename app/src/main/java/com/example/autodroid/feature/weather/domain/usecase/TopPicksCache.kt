package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.TopPick
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes

/**
 * In-memory TTL cache for home-screen top picks so cold starts do not always fan out
 * concurrent forecast requests across every featured city.
 *
 * Entries are keyed by the requested pick count (a 3-pick result must not satisfy a 5-pick
 * request) and every access is guarded by a lock because the cache is a process-wide singleton.
 * Empty lists are never stored, so a total failure (e.g. offline) is retried on the next load.
 */
@Singleton
class TopPicksCache @Inject constructor() {

    private class Entry(val picks: List<TopPick>, val atMillis: Long)

    private val lock = Any()
    private val entries = mutableMapOf<Int, Entry>()

    /** Returns the picks cached for [count] when within the 45-minute TTL; otherwise null. */
    fun getIfFresh(count: Int, nowMillis: Long = System.currentTimeMillis()): List<TopPick>? =
        synchronized(lock) {
            val entry = entries[count] ?: return null
            if (nowMillis - entry.atMillis <= TTL_MILLIS) entry.picks else null
        }

    /**
     * Stores [picks] for [count] and stamps [nowMillis]; empty lists are ignored. A partial result
     * (fewer picks) never replaces a still-fresh, larger entry, so a degraded forced refresh
     * cannot clobber a complete cache.
     */
    fun put(count: Int, picks: List<TopPick>, nowMillis: Long = System.currentTimeMillis()) {
        if (picks.isEmpty()) return
        synchronized(lock) {
            val existing = entries[count]
            val existingFresh = existing != null && nowMillis - existing.atMillis <= TTL_MILLIS
            if (existingFresh && existing!!.picks.size > picks.size) return
            entries[count] = Entry(picks, nowMillis)
        }
    }

    /** Drops every cached list so the next home load fetches again. */
    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    private companion object {
        val TTL_MILLIS = 45.minutes.inWholeMilliseconds
    }
}
