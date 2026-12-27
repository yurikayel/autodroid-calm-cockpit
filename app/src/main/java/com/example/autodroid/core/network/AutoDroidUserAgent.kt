package com.example.autodroid.core.network

import okhttp3.Interceptor
import okhttp3.Response

/** Single source of truth for the identifying User-Agent (required by Nominatim/Wikimedia policy). */
const val AUTO_DROID_USER_AGENT =
    "AutoDroid/1.0 (https://github.com/yurikayel/autodroid-calm-cockpit)"

/** Stamps [AUTO_DROID_USER_AGENT] on every outgoing request, replacing any existing value. */
class UserAgentInterceptor(private val userAgent: String = AUTO_DROID_USER_AGENT) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
}
