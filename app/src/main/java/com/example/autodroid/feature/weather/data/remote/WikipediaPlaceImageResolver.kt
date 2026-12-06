package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.feature.weather.data.remote.dto.WikipediaPage
import com.example.autodroid.feature.weather.data.remote.dto.WikipediaResponse
import com.example.autodroid.feature.weather.domain.util.CrashReporter
import kotlinx.coroutines.CancellationException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves a city postcard URL from English Wikipedia with redirects and search fallbacks.
 *
 * Lookup order:
 * 1. `pageimages` with `redirects=1` for the local display name (e.g. `La Habana` → `Havana`)
 * 2. Same for `"$name, $country"` when a country is present
 * 3. `list=search` then `pageimages` on the top hit
 *
 * Each step is isolated: if one throws, the error is reported and the next step still runs
 * (HTTP errors, missing pages), except network [IOException]s, which abort the remaining steps.
 * Missing pages and pages without a thumbnail/original are skipped.
 * When redirects return several pages, the thumbnail-bearing target is preferred
 * over a disambiguation original (map iteration order is undefined).
 */
@Singleton
class WikipediaPlaceImageResolver @Inject constructor(
    private val wikipediaApi: WikipediaApi,
    private val crashReporter: CrashReporter
) {

    /**
     * Best-effort thumbnail URL for [cityName] (and optional [country]), or null when none found.
     */
    suspend fun resolve(cityName: String, country: String? = null): String? {
        val name = cityName.trim()
        if (name.isEmpty()) return null
        var offline = false
        suspend fun step(label: String, block: suspend () -> String?): String? {
            if (offline) return null
            return try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // Network is down: later steps would only repeat the same slow failure.
                offline = true
                crashReporter.recordException(e, label)
                null
            } catch (e: Exception) {
                // HTTP errors / bad payloads: the next fallback may still succeed.
                crashReporter.recordException(e, label)
                null
            }
        }
        return step("Wikipedia image lookup by name") {
            extractImageUrl(wikipediaApi.getPageImage(titles = name))
        } ?: step("Wikipedia image lookup by name and country") {
            resolveWithCountry(name, country)
        } ?: step("Wikipedia image lookup via search") {
            resolveViaSearch(name, country)
        }
    }

    /** Tries `"$name, $country"` when [country] is non-blank. */
    private suspend fun resolveWithCountry(name: String, country: String?): String? {
        val countryTrimmed = country?.trim().orEmpty()
        if (countryTrimmed.isEmpty()) return null
        return extractImageUrl(wikipediaApi.getPageImage(titles = "$name, $countryTrimmed"))
    }

    /** Searches Wikipedia then loads pageimages for the first hit title. */
    private suspend fun resolveViaSearch(name: String, country: String?): String? {
        val countryTrimmed = country?.trim().orEmpty()
        val query = if (countryTrimmed.isEmpty()) name else "$name $countryTrimmed"
        val title = wikipediaApi.searchPages(srsearch = query)
            .query
            ?.search
            ?.firstOrNull()
            ?.title
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return extractImageUrl(wikipediaApi.getPageImage(titles = title))
    }

    /** Thumbnail/original URL from a pageimages response, or null. */
    private fun extractImageUrl(response: WikipediaResponse): String? {
        val page = response.query?.pages?.values
            ?.filter(::isUsablePage)
            ?.maxWithOrNull(pagePreference)
            ?: return null
        return page.thumbnail?.source ?: page.original?.source
    }

    /** True when [page] is a real article that carries at least one image URL. */
    private fun isUsablePage(page: WikipediaPage): Boolean {
        val missingOrInvalidId = page.missing != null || (page.pageid != null && page.pageid < 0L)
        return !missingOrInvalidId && (page.thumbnail != null || page.original != null)
    }

    private companion object {
        /**
         * Redirect payloads can include several pages; map iteration order is undefined.
         * Prefer a thumbnail, then original, then the highest MediaWiki page id (the target).
         */
        val pagePreference: Comparator<WikipediaPage> = compareBy<WikipediaPage> { page ->
            when {
                page.thumbnail != null -> 2
                page.original != null -> 1
                else -> 0
            }
        }.thenBy { it.pageid ?: Long.MIN_VALUE }
    }
}

