package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.core.network.CancellableWaiter
import com.example.autodroid.core.network.SystemCancellableWaiter
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Spaces request starts to hosts ending with [hostSuffix] by at least [minIntervalMs].
 *
 * Install it *inside* [RateLimitRetryInterceptor] so every attempt that reaches the host,
 * retries included, honors the spacing (Nominatim allows at most ~1 request per second).
 * The wait is cancellable.
 */
class HostRequestSpacer(
    private val hostSuffix: String,
    private val minIntervalMs: Long,
    private val waiter: CancellableWaiter = SystemCancellableWaiter
) : Interceptor {

    private val lock = Any()
    private var lastStartMs: Long? = null

    init {
        require(hostSuffix.isNotBlank()) { "hostSuffix must be non-blank" }
        require(minIntervalMs >= 0) { "minIntervalMs must be non-negative" }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (minIntervalMs > 0 && request.url.host.endsWith(hostSuffix, ignoreCase = true)) {
            synchronized(lock) {
                lastStartMs?.let { last ->
                    val wait = last + minIntervalMs - waiter.nowMs()
                    if (wait > 0) waiter.await(wait, chain.call())
                }
                lastStartMs = waiter.nowMs()
            }
        }
        return chain.proceed(request)
    }

    companion object {
        /** Minimum spacing between Nominatim request starts (policy: max 1 req/s). */
        const val NOMINATIM_MIN_INTERVAL_MS = 1_000L
    }
}
