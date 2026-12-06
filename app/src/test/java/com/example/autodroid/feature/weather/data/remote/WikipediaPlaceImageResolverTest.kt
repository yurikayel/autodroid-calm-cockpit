package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.core.network.RetrofitFactory
import com.example.autodroid.feature.weather.domain.util.CrashReporter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WikipediaPlaceImageResolverTest {
    private lateinit var server: MockWebServer
    private val reported = mutableListOf<Throwable>()
    private val reporter = object : CrashReporter {
        override fun recordException(throwable: Throwable, message: String?) { reported += throwable }
    }

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() { server.shutdown() }

    private fun resolver(): WikipediaPlaceImageResolver {
        val client = OkHttpClient()
        val api = RetrofitFactory(client, Json { ignoreUnknownKeys = true; coerceInputValues = true })
            .create(server.url("/")).create(WikipediaApi::class.java)
        return WikipediaPlaceImageResolver(api, reporter)
    }

    @Test fun fallsBackWhenFirstCallFails() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.requestUrl!!.queryParameter("titles")) {
                    "Foo, Bar" -> MockResponse().setBody(
                        """{"query":{"pages":{"1":{"pageid":1,"title":"Foo","thumbnail":{"source":"http://img/foo.jpg"}}}}}"""
                    )
                    "Foo" -> MockResponse().setResponseCode(500)
                    else -> MockResponse().setResponseCode(404)
                }
        }
        val url = resolver().resolve("Foo", "Bar")
        assertEquals("http://img/foo.jpg", url)
        assertEquals(1, reported.size)
    }

    @Test fun searchRestrictedToMainNamespace() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path!!.contains("list=search") ->
                    MockResponse().setBody("""{"query":{"search":[{"title":"Havana"}]}}""")
                request.path!!.contains("titles=Havana") ->
                    MockResponse().setBody(
                        """{"query":{"pages":{"2":{"pageid":2,"title":"Havana","original":{"source":"http://img/h.jpg"}}}}}"""
                    )
                else -> MockResponse().setBody("""{"query":{"pages":{"-1":{"pageid":-1,"missing":""}}}}""")
            }
        }
        assertEquals("http://img/h.jpg", resolver().resolve("La Habana"))
        val searchReq = generateSequence { server.takeRequest(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
            .first { it.path!!.contains("list=search") }
        assertTrue(searchReq.path!!.contains("srnamespace=0"))
    }

    @Test fun networkFailureAbortsRemainingSteps() = runBlocking {
        var calls = 0
        val api = object : WikipediaApi {
            override suspend fun getPageImage(
                titles: String, action: String, prop: String, format: String,
                piprop: String, pithumbsize: Int, redirects: Int
            ): com.example.autodroid.feature.weather.data.remote.dto.WikipediaResponse {
                calls++
                throw java.net.UnknownHostException("offline")
            }

            override suspend fun searchPages(
                srsearch: String, action: String, list: String, format: String,
                srlimit: Int, srnamespace: Int
            ): com.example.autodroid.feature.weather.data.remote.dto.WikipediaResponse {
                calls++
                throw java.net.UnknownHostException("offline")
            }
        }
        assertEquals(null, WikipediaPlaceImageResolver(api, reporter).resolve("Foo", "Bar"))
        assertEquals(1, calls)
    }
}
