package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.domain.model.AppError
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

/**
 * Maps a data-layer exception onto the domain [AppError] taxonomy.
 *
 * HTTP mapping:
 * - 404 / 410 → [AppError.ApiError.NotFound] (the resource is gone; retrying will not help)
 * - 429 → [AppError.ApiError.RateLimitExceeded]
 * - 408 → [AppError.NetworkError.Timeout]
 * - anything else → [AppError.NetworkError.ServerError] carrying the status code. The domain has
 *   no dedicated client/auth error yet, so 401/403/400 keep their code here and callers use
 *   [isTransient] to tell a permanent 4xx apart from a retryable 5xx.
 */
internal fun Exception.toAppError(): AppError {
    if (this is CancellationException) throw this
    return when (this) {
        is java.net.SocketTimeoutException -> AppError.NetworkError.Timeout
        is javax.net.ssl.SSLException -> AppError.NetworkError.Unknown(this)
        is java.net.UnknownHostException,
        is java.net.ConnectException,
        is java.net.NoRouteToHostException -> AppError.NetworkError.NoConnectivity
        is IOException -> AppError.NetworkError.Unknown(this)
        is HttpException -> {
            when (code()) {
                404, 410 -> AppError.ApiError.NotFound
                429 -> AppError.ApiError.RateLimitExceeded
                408 -> AppError.NetworkError.Timeout
                else -> AppError.NetworkError.ServerError(code())
            }
        }
        else -> AppError.Unknown(this)
    }
}

/**
 * True when the same request may succeed later without any change on our side: connectivity
 * loss, timeouts, rate limits and 5xx. Client errors (4xx, not found) and unexpected failures
 * (parse errors, bugs) are permanent — retrying them only burns quota and battery.
 */
internal fun AppError.isTransient(): Boolean {
    if (this is AppError.NetworkError.ServerError) return code >= SERVER_ERROR_MIN
    return this == AppError.NetworkError.NoConnectivity ||
        this == AppError.NetworkError.Timeout ||
        this == AppError.ApiError.RateLimitExceeded ||
        this is AppError.NetworkError.Unknown
}

private const val SERVER_ERROR_MIN = 500
