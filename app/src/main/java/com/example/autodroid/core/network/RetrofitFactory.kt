package com.example.autodroid.core.network

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Builds [Retrofit] instances that share one [OkHttpClient] and JSON configuration. */
class RetrofitFactory(
    private val client: OkHttpClient,
    private val json: Json
) {
    /**
     * Retrofit for an HTTPS [baseUrl] (must end with `/`).
     *
     * Matches `network_security_config.xml` (`cleartextTrafficPermitted="false"`) by failing
     * closed on cleartext `http://` or malformed URLs. Use the [HttpUrl] overload for local
     * `MockWebServer` tests.
     */
    fun create(baseUrl: String): Retrofit {
        val parsed = baseUrl.toHttpUrl()
        require(parsed.isHttps) {
            "Retrofit baseUrl must use HTTPS (got '${parsed.scheme}')"
        }
        return create(parsed)
    }

    /** Retrofit for [baseUrl], e.g. a MockWebServer URL in tests. */
    fun create(baseUrl: HttpUrl): Retrofit = builder().baseUrl(baseUrl).build()

    private fun builder(): Retrofit.Builder = Retrofit.Builder()
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
}
