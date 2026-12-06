package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.domain.model.AppError
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class WeatherRepositoryErrorExtTest {

    private fun http(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody(null)))

    @Test
    fun `network exceptions map to network errors`() {
        assertEquals(AppError.NetworkError.Timeout, SocketTimeoutException().toAppError())
        assertEquals(AppError.NetworkError.NoConnectivity, UnknownHostException().toAppError())
        assertEquals(AppError.NetworkError.NoConnectivity, ConnectException().toAppError())
        assertTrue(IOException("reset").toAppError() is AppError.NetworkError.Unknown)
    }

    @Test
    fun `http codes map to api and server errors`() {
        assertEquals(AppError.ApiError.NotFound, http(404).toAppError())
        assertEquals(AppError.ApiError.NotFound, http(410).toAppError())
        assertEquals(AppError.ApiError.RateLimitExceeded, http(429).toAppError())
        assertEquals(AppError.NetworkError.Timeout, http(408).toAppError())
        assertEquals(AppError.NetworkError.ServerError(401), http(401).toAppError())
        assertEquals(AppError.NetworkError.ServerError(403), http(403).toAppError())
        assertEquals(AppError.NetworkError.ServerError(503), http(503).toAppError())
    }

    @Test
    fun `parse failures are unknown`() {
        assertTrue(SerializationException("bad").toAppError() is AppError.Unknown)
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is rethrown`() {
        CancellationException("stop").toAppError()
    }

    @Test
    fun `transient vs permanent classification`() {
        assertTrue(AppError.NetworkError.NoConnectivity.isTransient())
        assertTrue(AppError.NetworkError.Timeout.isTransient())
        assertTrue(AppError.ApiError.RateLimitExceeded.isTransient())
        assertTrue(AppError.NetworkError.ServerError(502).isTransient())
        assertTrue(AppError.NetworkError.Unknown(IOException()).isTransient())

        assertFalse(AppError.ApiError.NotFound.isTransient())
        assertFalse(AppError.NetworkError.ServerError(401).isTransient())
        assertFalse(AppError.NetworkError.ServerError(403).isTransient())
        assertFalse(AppError.NetworkError.ServerError(400).isTransient())
        assertFalse(AppError.Unknown(IllegalStateException()).isTransient())
    }
}
