package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.core.network.SystemCancellableWaiter
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RateLimitRetryInterceptorTest {

    private lateinit var server: MockWebServer
    private val waiter = FakeWaiter()

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() { server.shutdown() }

    private fun client(
        interceptor: RateLimitRetryInterceptor = RateLimitRetryInterceptor(waiter, { 0.0 })
    ) = OkHttpClient.Builder().addInterceptor(interceptor).build()

    private fun get() = Request.Builder().url(server.url("/x")).build()

    @Test fun retriesOn429ThenSucceeds() {
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val response = client().newCall(get()).execute()
        assertEquals(200, response.code)
        assertEquals(2, server.requestCount)
        assertEquals(listOf(500L), waiter.waits) // backoff 1000 → 500 + 0 jitter
    }

    @Test fun honorsRetryAfterSeconds() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "3"))
        server.enqueue(MockResponse().setResponseCode(200))
        assertEquals(200, client().newCall(get()).execute().code)
        assertEquals(listOf(3_000L), waiter.waits)
    }

    @Test fun honorsRetryAfterHttpDate() {
        val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(8))
        val parsed = RateLimitRetryInterceptor().parseRetryAfterMs(date)
        assertTrue("was $parsed", parsed != null && parsed in 5_000L..8_000L)
        assertEquals(null, RateLimitRetryInterceptor().parseRetryAfterMs("garbage"))
    }

    @Test fun retryAfterBeyondTotalBudgetReturnsResponseWithoutWaiting() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "120"))
        val response = client().newCall(get()).execute()
        assertEquals(429, response.code)
        assertEquals(1, server.requestCount)
        assertTrue(waiter.waits.isEmpty())
    }

    @Test fun stopsAfterMaxRetries() {
        repeat(10) { server.enqueue(MockResponse().setResponseCode(503)) }
        val response = client().newCall(get()).execute()
        assertEquals(503, response.code)
        assertEquals(1 + RateLimitRetryInterceptor.MAX_RETRIES, server.requestCount)
    }

    @Test fun retries5xxThenSucceeds() {
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(MockResponse().setResponseCode(200))
        assertEquals(200, client().newCall(get()).execute().code)
    }

    @Test fun doesNotRetry404() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(404, client().newCall(get()).execute().code)
        assertEquals(1, server.requestCount)
    }

    @Test fun retriesIoExceptionOnce() {
        var calls = 0
        val failing = OkHttpClient.Builder()
            .addInterceptor(RateLimitRetryInterceptor(waiter, { 0.0 }))
            .addInterceptor { chain ->
                if (calls++ == 0) throw IOException("boom") else chain.proceed(chain.request())
            }
            .build()
        server.enqueue(MockResponse().setResponseCode(200))
        assertEquals(200, failing.newCall(get()).execute().code)
        assertEquals(2, calls)
    }

    @Test fun doesNotRetryPost() {
        server.enqueue(MockResponse().setResponseCode(429))
        val post = Request.Builder().url(server.url("/x"))
            .post("".toRequestBody(null)).build()
        assertEquals(429, client().newCall(post).execute().code)
        assertEquals(1, server.requestCount)
    }

    @Test fun cancellationInterruptsBackoffQuickly() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "15"))
        val real = client(RateLimitRetryInterceptor(SystemCancellableWaiter, { 0.0 }))
        val done = CountDownLatch(1)
        var failure: IOException? = null
        val call = real.newCall(get())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { failure = e; done.countDown() }
            override fun onResponse(call: Call, response: Response) { response.close(); done.countDown() }
        })
        Thread.sleep(300) // first attempt answered, now backing off
        val start = System.nanoTime()
        call.cancel()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("took ${elapsedMs}ms", elapsedMs < 200)
        assertTrue(failure != null)
    }
}
