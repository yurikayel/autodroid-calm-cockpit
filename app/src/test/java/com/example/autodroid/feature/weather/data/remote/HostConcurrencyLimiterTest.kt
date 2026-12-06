package com.example.autodroid.feature.weather.data.remote

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HostConcurrencyLimiterTest {

    private fun stub(onProceed: () -> Unit = {}) = okhttp3.Interceptor { chain ->
        onProceed()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body("".toByteArray().toResponseBody(null)).build()
    }

    private val url = "http://api.test.example/x"

    @Test fun capsConcurrentCalls() {
        val current = AtomicInteger()
        val peak = AtomicInteger()
        val client = OkHttpClient.Builder()
            .addInterceptor(HostConcurrencyLimiter(2, "test.example"))
            .addInterceptor(stub {
                peak.accumulateAndGet(current.incrementAndGet(), ::maxOf)
                Thread.sleep(80)
                current.decrementAndGet()
            })
            .build()
        val threads = List(6) { Thread { client.newCall(Request.Builder().url(url).build()).execute().close() } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(2, peak.get())
    }

    @Test fun otherHostsAreNotGated() {
        val limiter = HostConcurrencyLimiter(1, "nominatim.test")
        val waiter = FakeWaiter()
        val client = OkHttpClient.Builder()
            .addInterceptor(HostConcurrencyLimiter(1, "nominatim.test", 1_000, waiter))
            .addInterceptor(stub()).build()
        repeat(3) { client.newCall(Request.Builder().url(url).build()).execute().close() }
        assertTrue(waiter.waits.isEmpty())
        assertTrue(limiter.toString().isNotEmpty())
    }

    @Test fun spacesNominatimStartsByOneSecond() {
        val waiter = FakeWaiter()
        val client = OkHttpClient.Builder()
            .addInterceptor(
                HostConcurrencyLimiter(
                    HostConcurrencyLimiter.NOMINATIM_MAX_IN_FLIGHT, "test.example",
                    HostConcurrencyLimiter.NOMINATIM_MIN_INTERVAL_MS, waiter
                )
            )
            .addInterceptor(stub()).build()
        repeat(3) { client.newCall(Request.Builder().url(url).build()).execute().close() }
        assertEquals(listOf(1_000L, 1_000L), waiter.waits)
        waiter.now += 5_000
        client.newCall(Request.Builder().url(url).build()).execute().close()
        assertEquals(2, waiter.waits.size) // already > 1 s since last start: no wait
    }

    @Test fun canceledCallStopsWaitingForSlot() {
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(HostConcurrencyLimiter(1, "test.example"))
            .addInterceptor(stub { release.await(5, TimeUnit.SECONDS) })
            .build()
        val holder = Thread { client.newCall(Request.Builder().url(url).build()).execute().close() }
        holder.start()
        Thread.sleep(150)
        val done = CountDownLatch(1)
        val waiting = client.newCall(Request.Builder().url(url).build())
        waiting.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = done.countDown()
            override fun onResponse(call: Call, response: Response) { response.close(); done.countDown() }
        })
        Thread.sleep(150)
        val start = System.nanoTime()
        waiting.cancel()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        val ms = (System.nanoTime() - start) / 1_000_000
        release.countDown()
        holder.join()
        assertTrue("took ${ms}ms", ms < 200)
    }
}
