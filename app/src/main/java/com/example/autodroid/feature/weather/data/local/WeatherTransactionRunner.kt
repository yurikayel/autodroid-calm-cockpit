package com.example.autodroid.feature.weather.data.local

import androidx.room.withTransaction

/**
 * Runs a block of DAO calls inside one SQLite transaction.
 *
 * Collaborators depend on this seam instead of [WeatherDatabase] directly so multi-statement
 * read-modify-write sequences (eviction, forecast upsert that preserves view metadata) are atomic
 * in production while JVM tests can substitute a pass-through runner.
 */
interface WeatherTransactionRunner {
    /** Executes [block] atomically and returns its result. */
    suspend fun <T> inTransaction(block: suspend () -> T): T
}

/** Room-backed [WeatherTransactionRunner]; provided by `DatabaseModule`. */
class RoomWeatherTransactionRunner(
    private val database: WeatherDatabase
) : WeatherTransactionRunner {
    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        database.withTransaction { block() }
}
