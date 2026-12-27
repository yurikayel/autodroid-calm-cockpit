package com.example.autodroid.feature.weather.di

import com.example.autodroid.BuildConfig
import com.example.autodroid.core.network.RetrofitFactory
import com.example.autodroid.core.network.UserAgentInterceptor
import com.example.autodroid.feature.weather.data.remote.ForecastApi
import com.example.autodroid.feature.weather.data.remote.GeocodingApi
import com.example.autodroid.feature.weather.data.remote.HostConcurrencyLimiter
import com.example.autodroid.feature.weather.data.remote.HostRequestSpacer
import com.example.autodroid.feature.weather.data.remote.MarineApi
import com.example.autodroid.feature.weather.data.remote.NominatimApi
import com.example.autodroid.feature.weather.data.remote.RateLimitRetryInterceptor
import com.example.autodroid.feature.weather.data.remote.WikipediaApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Hilt module for providing network-related dependencies.
 * Configures Retrofit and OkHttp for API communication.
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /** Lenient JSON for Open-Meteo / Wikipedia / Nominatim payloads. */
    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /**
     * Shared OkHttp client: identifying User-Agent, Open-Meteo and Nominatim gates (Nominatim also
     * spaced 1 s apart), 429/5xx/IO retries, a whole-call timeout, and debug-only body logs.
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val builder = sharedOkHttpBuilder()
        if (BuildConfig.DEBUG) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BODY
                }
            )
        }
        return builder.build()
    }

    /** Timeouts, User-Agent, host gates, and retry — shared by debug and release. */
    private fun sharedOkHttpBuilder(): OkHttpClient.Builder =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .addInterceptor(UserAgentInterceptor())
            .addInterceptor(
                HostConcurrencyLimiter(
                    HostConcurrencyLimiter.OPEN_METEO_MAX_IN_FLIGHT,
                    HostConcurrencyLimiter.OPEN_METEO_HOST_SUFFIX
                )
            )
            .addInterceptor(
                HostConcurrencyLimiter(
                    HostConcurrencyLimiter.NOMINATIM_MAX_IN_FLIGHT,
                    HostConcurrencyLimiter.NOMINATIM_HOST_SUFFIX
                )
            )
            .addInterceptor(RateLimitRetryInterceptor())
            // Inside the retry loop so retried attempts are spaced too.
            .addInterceptor(
                HostRequestSpacer(
                    HostConcurrencyLimiter.NOMINATIM_HOST_SUFFIX,
                    HostRequestSpacer.NOMINATIM_MIN_INTERVAL_MS
                )
            )

    /** Upper bound for one logical call including retries and gate waits. */
    private const val CALL_TIMEOUT_SECONDS = 45L

    /** One factory for every Retrofit instance so all APIs share client, JSON and base-URL handling. */
    @Provides
    @Singleton
    fun provideRetrofitFactory(okHttpClient: OkHttpClient, json: Json): RetrofitFactory =
        RetrofitFactory(okHttpClient, json)

    /** Typed geocoding API. */
    @Provides
    @Singleton
    fun provideGeocodingApi(factory: RetrofitFactory): GeocodingApi =
        factory.create(GeocodingApi.BASE_URL).create(GeocodingApi::class.java)

    /** Typed Wikipedia API. */
    @Provides
    @Singleton
    fun provideWikipediaApi(factory: RetrofitFactory): WikipediaApi =
        factory.create(WikipediaApi.BASE_URL).create(WikipediaApi::class.java)

    /** Typed forecast API. */
    @Provides
    @Singleton
    fun provideForecastApi(factory: RetrofitFactory): ForecastApi =
        factory.create(ForecastApi.BASE_URL).create(ForecastApi::class.java)

    /** Typed marine API. */
    @Provides
    @Singleton
    fun provideMarineApi(factory: RetrofitFactory): MarineApi =
        factory.create(MarineApi.BASE_URL).create(MarineApi::class.java)

    /** Typed Nominatim API. */
    @Provides
    @Singleton
    fun provideNominatimApi(factory: RetrofitFactory): NominatimApi =
        factory.create(NominatimApi.BASE_URL).create(NominatimApi::class.java)
}
