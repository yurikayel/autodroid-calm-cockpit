package com.example.autodroid.feature.weather.data.remote

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostRequestSpacerTest {
    private val waiter = FakeWaiter()
    private val url = "http://api.test.example/x"

    private fun stub(codes: ArrayDeque<Int> = ArrayDeque(listOf(200))) = okhttp3.Interceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(codes.removeFirstOrNull() ?: 200).message("m").body("".toResponseBody(null)).build()
    }

    @Test fun spacesStartsByOneSecond() {
        val client = OkHttpClient.Builder()
            .addInterceptor(HostRequestSpacer("test.example", HostRequestSpacer.NOMINATIM_MIN_INTERVAL_MS, waiter))
            .addInterceptor(stub()).build()
        repeat(3) { client.newCall(Request.Builder().url(url).build()).execute().close() }
        assertEquals(listOf(1_000L, 1_000L), waiter.waits)
        waiter.now += 5_000
        client.newCall(Request.Builder().url(url).build()).execute().close()
        assertEquals(2, waiter.waits.size)
    }

    @Test fun otherHostsAreNotSpaced() {
        val client = OkHttpClient.Builder()
            .addInterceptor(HostRequestSpacer("nominatim.test", 1_000, waiter))
            .addInterceptor(stub()).build()
        repeat(3) { client.newCall(Request.Builder().url(url).build()).execute().close() }
        assertTrue(waiter.waits.isEmpty())
    }

    @Test fun retriedAttemptsAreSpacedToo() {
        val client = OkHttpClient.Builder()
            .addInterceptor(RateLimitRetryInterceptor(waiter, { 0.0 }))
            .addInterceptor(HostRequestSpacer("test.example", 1_000, waiter))
            .addInterceptor(stub(ArrayDeque(listOf(429, 200)))).build()
        val code = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
        assertEquals(200, code)
        // retry backoff 500 ms, then the spacer tops it up to the full second since the first start
        assertEquals(listOf(500L, 500L), waiter.waits)
    }
}
