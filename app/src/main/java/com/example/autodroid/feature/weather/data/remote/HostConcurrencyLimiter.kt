package com.example.autodroid.feature.weather.data.remote

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Caps concurrent HTTP calls whose host ends with [hostSuffix]. Request spacing lives in
 * [HostRequestSpacer], which sits inside the retry interceptor so retries are spaced too.
 *
 * Forecast, geocoding, and marine all live under `open-meteo.com`. Top picks, nearby
 * prefetch, country-warm, and WorkManager are separate Kotlin lanes — without a shared
 * gate they can still stack past Open-Meteo's courtesy limit. Wikipedia is another host
 * and is not gated here. Nominatim uses a second limiter (1 in-flight + [HostRequestSpacer]) on the same client.
 *
 * Placed outside [RateLimitRetryInterceptor] so a 429 backoff keeps occupying a slot
 * instead of letting another lane fire during the sleep. Waiting for a slot or for the spacing
 * window is cancellable: a canceled call fails with [IOException] without touching the network.
 */
class HostConcurrencyLimiter(
    private val maxInFlight: Int,
    private val hostSuffix: String
) : Interceptor {

    private val gate = Semaphore(maxInFlight, true)

    init {
        require(maxInFlight > 0) { "maxInFlight must be positive" }
        require(hostSuffix.isNotBlank()) { "hostSuffix must be non-blank" }
    }

    /** Acquires a slot for matching hosts, then proceeds; non-matching hosts skip the gate. */
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.endsWith(hostSuffix, ignoreCase = true)) {
            return chain.proceed(request)
        }
        acquire(chain)
        try {
            return chain.proceed(request)
        } finally {
            gate.release()
        }
    }

    private fun acquire(chain: Interceptor.Chain) {
        try {
            while (!gate.tryAcquire(POLL_MS, TimeUnit.MILLISECONDS)) {
                if (chain.call().isCanceled()) throw IOException("Canceled")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted waiting for a $hostSuffix slot", e)
        }
        if (chain.call().isCanceled()) {
            gate.release()
            throw IOException("Canceled")
        }
    }

    companion object {
        private const val POLL_MS = 50L

        /** Shared suffix for forecast, geocoding, and marine hosts. */
        const val OPEN_METEO_HOST_SUFFIX = "open-meteo.com"

        /** Matches [com.example.autodroid.feature.weather.data.worker.LocationSyncer] chunk size. */
        const val OPEN_METEO_MAX_IN_FLIGHT = 3

        /** Nominatim lives under this OSM suffix (`nominatim.openstreetmap.org`). */
        const val NOMINATIM_HOST_SUFFIX = "openstreetmap.org"

        /** Nominatim usage policy is ~1 request per second; one in-flight is the hard cap. */
        const val NOMINATIM_MAX_IN_FLIGHT = 1

    }
}
