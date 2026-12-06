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

    @Volatile private var holdingHook: CountDownLatch? = null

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

    @Test fun canceledCallStopsWaitingForSlot() {
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(HostConcurrencyLimiter(1, "test.example"))
            .addInterceptor(stub { holdingHook?.countDown(); release.await(5, TimeUnit.SECONDS) })
            .build()
        val holding = CountDownLatch(1)
        val holder = Thread { client.newCall(Request.Builder().url(url).build()).execute().close() }
        holdingHook = holding
        holder.start()
        assertTrue(holding.await(5, TimeUnit.SECONDS))
        val done = CountDownLatch(1)
        val waiting = client.newCall(Request.Builder().url(url).build())
        waiting.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = done.countDown()
            override fun onResponse(call: Call, response: Response) { response.close(); done.countDown() }
        })
        val start = System.nanoTime()
        waiting.cancel()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        val ms = (System.nanoTime() - start) / 1_000_000
        release.countDown()
        holder.join()
        assertTrue("took ${ms}ms", ms < 1_000)
    }
}
