package com.example.autodroid.core.network

import okhttp3.Call
import java.io.IOException

/**
 * Clock + sleeper used by interceptors that must wait (rate-limit backoff, request spacing).
 * Injectable so tests can run without real time.
 */
interface CancellableWaiter {
    /** Monotonic time in milliseconds. */
    fun nowMs(): Long

    /** Waits [durationMs]; throws [IOException] as soon as [call] is canceled or the thread interrupted. */
    @Throws(IOException::class)
    fun await(durationMs: Long, call: Call)
}

/** Real-time implementation: sleeps in short slices so [Call.cancel] is noticed within [SLICE_MS]. */
object SystemCancellableWaiter : CancellableWaiter {
    private const val SLICE_MS = 25L

    override fun nowMs(): Long = System.nanoTime() / NANOS_PER_MS

    override fun await(durationMs: Long, call: Call) {
        val deadline = nowMs() + durationMs
        while (true) {
            if (call.isCanceled()) throw IOException("Canceled")
            val remaining = deadline - nowMs()
            if (remaining <= 0) return
            try {
                Thread.sleep(minOf(remaining, SLICE_MS))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Interrupted while waiting", e)
            }
        }
    }

    private const val NANOS_PER_MS = 1_000_000L
}
