package com.example.autodroid.feature.weather.data.catalog

import android.content.Context
import com.example.autodroid.BuildConfig
import com.example.autodroid.feature.weather.domain.usecase.CountryCityEntry
import com.example.autodroid.feature.weather.domain.util.CrashReporter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads the bundled country-city JSON (`assets/country_cities.json`). Domain
 * [com.example.autodroid.feature.weather.domain.usecase.CountryCityCatalog] stays Android-free.
 *
 * A missing, malformed or empty asset disables country warming entirely, so it must not fail
 * silently: debug builds throw (the bug surfaces on first launch), release builds log an error
 * and degrade to an empty catalog rather than crash a driver's head unit.
 */
@Singleton
class CountryCityCatalogLoader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val json: Json,
    private val crashReporter: CrashReporter
) {
    /** Parses `country_cities.json`; see class doc for failure behaviour. */
    fun load(): List<CountryCityEntry> {
        val text = try {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            return fail("Asset $ASSET_NAME is missing", e)
        }
        return try {
            parse(json, text).ifEmpty { fail("Asset $ASSET_NAME has no entries", null) }
        } catch (e: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException extends IllegalArgumentException.
            fail("Asset $ASSET_NAME is malformed", e)
        }
    }

    private fun fail(message: String, cause: Throwable?): List<CountryCityEntry> {
        if (BuildConfig.DEBUG) throw IllegalStateException(message, cause)
        crashReporter.recordException(IllegalStateException(message, cause), "Country warming disabled")
        return emptyList()
    }

    internal companion object {
        const val ASSET_NAME = "country_cities.json"

        /** Pure parse step; throws [IllegalArgumentException] on malformed JSON. */
        fun parse(json: Json, text: String): List<CountryCityEntry> =
            json.decodeFromString<List<CountryCityEntry>>(text)
    }
}
