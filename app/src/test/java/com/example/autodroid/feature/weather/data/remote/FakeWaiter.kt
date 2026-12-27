package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.core.network.CancellableWaiter
import okhttp3.Call

/** Virtual clock: [await] just advances time and records the requested durations. */
class FakeWaiter : CancellableWaiter {
    @Volatile var now = 0L
    val waits = java.util.Collections.synchronizedList(mutableListOf<Long>())

    override fun nowMs(): Long = now

    override fun await(durationMs: Long, call: Call) {
        waits += durationMs
        now += durationMs
    }
}
