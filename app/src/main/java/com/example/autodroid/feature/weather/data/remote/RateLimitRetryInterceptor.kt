package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.core.network.CancellableWaiter
import com.example.autodroid.core.network.SystemCancellableWaiter
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit

/**
 * Retries idempotent GET requests on HTTP 429, transient 5xx (500/502/503/504) and [IOException].
 *
 * - IOExceptions are retried once, except DNS/connect/TLS failures (offline) which fail fast.
 * - `Retry-After` is honored as delta-seconds or HTTP-date; otherwise exponential backoff with jitter.
 * - Waits are cancellable ([CancellableWaiter]) so a canceled call stops immediately.
 * - Total time spent waiting is capped by [maxTotalWaitMs]; when the next wait would exceed it,
 *   the last response is returned (or the last [IOException] rethrown) instead of blocking longer.
 */
class RateLimitRetryInterceptor(
    private val waiter: CancellableWaiter = SystemCancellableWaiter,
    private val random: () -> Double = Math::random,
    private val maxRetries: Int = MAX_RETRIES,
    private val maxTotalWaitMs: Long = MAX_TOTAL_WAIT_MS
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") {
            return chain.proceed(request)
        }
        val call = chain.call()

        var attempt = 0
        var ioFailures = 0
        var totalWaitMs = 0L
        while (true) {
            var response: Response? = null
            var failure: IOException? = null
            try {
                response = chain.proceed(request)
            } catch (e: IOException) {
                if (call.isCanceled() || !isTransient(e) || ioFailures++ >= MAX_IO_RETRIES) throw e
                failure = e
            }

            if (response != null && !isRetryable(response.code)) return response
            if (attempt >= maxRetries) return response ?: throw failure!!

            val delayMs = retryDelayMs(response?.header(RETRY_AFTER_HEADER), attempt)
            if (totalWaitMs + delayMs > maxTotalWaitMs) return response ?: throw failure!!
            response?.close()

            waiter.await(delayMs, call)
            totalWaitMs += delayMs
            attempt++
        }
    }

    /** Offline/TLS/refused failures will not fix themselves within a backoff window; fail fast. */
    private fun isTransient(e: IOException): Boolean =
        e !is UnknownHostException && e !is SSLException && e !is ConnectException &&
            e !is NoRouteToHostException

    private fun isRetryable(code: Int): Boolean =
        code == HTTP_TOO_MANY_REQUESTS || code in RETRYABLE_SERVER_CODES

    /** Delay from [Retry-After] when parseable (plus small jitter); otherwise jittered exponential backoff. */
    private fun retryDelayMs(retryAfterHeader: String?, attempt: Int): Long {
        parseRetryAfterMs(retryAfterHeader)?.let { ms ->
            return ms + (random() * MAX_RETRY_AFTER_JITTER_MS).toLong()
        }
        val base = INITIAL_BACKOFF_MS shl attempt
        return base / 2 + (random() * base / 2).toLong()
    }

    internal fun parseRetryAfterMs(header: String?): Long? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let {
            return TimeUnit.SECONDS.toMillis(it.coerceIn(0, MAX_RETRY_AFTER_SECONDS))
        }
        return try {
            val target = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            (target - System.currentTimeMillis()).coerceIn(0, TimeUnit.SECONDS.toMillis(MAX_RETRY_AFTER_SECONDS))
        } catch (_: DateTimeParseException) {
            null
        }
    }

    companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val RETRY_AFTER_HEADER = "Retry-After"
        const val MAX_RETRIES = 3
        const val MAX_IO_RETRIES = 1
        private const val MAX_RETRY_AFTER_SECONDS = 3_600L
        const val INITIAL_BACKOFF_MS = 1_000L
        const val MAX_TOTAL_WAIT_MS = 20_000L
        private const val MAX_RETRY_AFTER_JITTER_MS = 250.0
        private val RETRYABLE_SERVER_CODES = setOf(500, 502, 503, 504)
    }
}
