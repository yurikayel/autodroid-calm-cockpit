package com.example.autodroid.core.network

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Builds [Retrofit] instances that share one [OkHttpClient] and JSON configuration. */
class RetrofitFactory(
    private val client: OkHttpClient,
    private val json: Json
) {
    /** Retrofit for [baseUrl] (must end with `/`). */
    fun create(baseUrl: String): Retrofit = builder().baseUrl(baseUrl).build()

    /** Retrofit for [baseUrl], e.g. a MockWebServer URL in tests. */
    fun create(baseUrl: HttpUrl): Retrofit = builder().baseUrl(baseUrl).build()

    private fun builder(): Retrofit.Builder = Retrofit.Builder()
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
}
