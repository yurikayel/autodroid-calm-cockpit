package com.example.autodroid.core.navigation

import com.example.autodroid.core.navigation.data.remote.OsrmApi
import com.example.autodroid.core.navigation.data.repository.NavigationRepositoryImpl
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NavigationRepositoryImplTest {

    private lateinit var server: MockWebServer
    private lateinit var repo: NavigationRepositoryImpl

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(OsrmApi::class.java)
        repo = NavigationRepositoryImpl(api)
    }

    @After
    fun tearDown() = server.shutdown()

    private suspend fun fetch() = repo.fetchRoute("A", -46.6, -23.5, "B", -47.0, -22.9)

    private fun routeJson(points: Int, steps: String = "[]") = buildString {
        append("""{"code":"Ok","routes":[{"distance":1234.5,"duration":600.0,"geometry":{"coordinates":[""")
        append((0 until points).joinToString(",") { "[${-46.0 - it * 0.001},${-23.0 + it * 0.001}]" })
        append("""]},"legs":[{"steps":$steps}]}]}""")
    }

    private fun enqueue(body: String, code: Int = 200) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body).addHeader("Content-Type", "application/json"))

    @Test
    fun `success builds route with steps and distance`() = runTest {
        val steps = """[
            {"distance":100.0,"duration":10.0,"name":"Rua A","maneuver":{"type":"depart","modifier":"north","location":[-46.0,-23.0]}},
            {"distance":200.0,"duration":20.0,"name":"Rua B","maneuver":{"type":"turn","modifier":"left","location":[-46.1,-23.1]}},
            {"distance":0.0,"duration":0.0,"name":"","maneuver":{"type":"arrive","location":[-46.2,-23.2]}}
        ]"""
        enqueue(routeJson(5, steps))

        val result = fetch() as RouteResult.Success

        assertEquals(5, result.route.polyline.size)
        assertEquals(1234.5, result.route.distanceMeters, 0.0)
        assertEquals(3, result.route.steps.size)
        assertEquals("Turn left onto Rua B", result.route.steps[1].instruction)
        assertEquals(-23.1, result.route.steps[1].location.latitude, 0.0)
        assertEquals("Arrive at your destination", result.route.steps[2].instruction)
    }

    @Test
    fun `request path keeps semicolon and comma unencoded and asks for steps`() = runTest {
        enqueue(routeJson(2))
        fetch()
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/route/v1/driving/-46.6,-23.5;-47.0,-22.9?"))
        assertTrue(path, path.contains("steps=true"))
        assertTrue(path, path.contains("overview=full"))
        assertTrue(path, !path.contains("%3B") && !path.contains("%2C"))
    }

    @Test
    fun `code NoRoute with 200 is NoRoute`() = runTest {
        enqueue("""{"code":"NoRoute","routes":[]}""")
        assertEquals(RouteResult.NoRoute, fetch())
    }

    @Test
    fun `http 400 with NoRoute body is NoRoute`() = runTest {
        enqueue("""{"code":"NoRoute","message":"Impossible route"}""", 400)
        assertEquals(RouteResult.NoRoute, fetch())
    }

    @Test
    fun `Ok with empty routes is NoRoute`() = runTest {
        enqueue("""{"code":"Ok","routes":[]}""")
        assertEquals(RouteResult.NoRoute, fetch())
    }

    @Test
    fun `http 500 is ServerError`() = runTest {
        enqueue("boom", 500)
        val result = fetch() as RouteResult.ServerError
        assertEquals(500, result.httpCode)
    }

    @Test
    fun `malformed json is ParseError`() = runTest {
        enqueue("{not json")
        assertTrue(fetch() is RouteResult.ParseError)
    }

    @Test
    fun `malformed coordinate is ParseError not silently dropped`() = runTest {
        enqueue("""{"code":"Ok","routes":[{"distance":1.0,"duration":1.0,"geometry":{"coordinates":[[1.0,2.0],[3.0]]}}]}""")
        assertTrue(fetch() is RouteResult.ParseError)
    }

    @Test
    fun `dropped connection is NetworkError`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertTrue(fetch() is RouteResult.NetworkError)
    }

    @Test
    fun `getRoute wrapper returns null on failure and route on success`() = runTest {
        enqueue("boom", 500)
        assertEquals(null, repo.getRoute("A", 0.0, 0.0, "B", 1.0, 1.0))
        enqueue(routeJson(3))
        assertEquals(3, repo.getRoute("A", 0.0, 0.0, "B", 1.0, 1.0)!!.polyline.size)
    }

    @Test
    fun `downsample never exceeds 100 points and keeps endpoints`() {
        for (n in listOf(0, 1, 2, 99, 100, 101, 150, 199, 200, 201, 1000, 5001)) {
            val geometry = List(n) { listOf(it.toDouble(), -it.toDouble()) }
            val out = NavigationRepositoryImpl.downsamplePolyline(geometry)
            assertTrue("n=$n -> ${out.size}", out.size <= 100)
            if (n > 0) {
                assertEquals(0.0, out.first().longitude, 0.0)
                assertEquals((n - 1).toDouble(), out.last().longitude, 0.0)
                assertEquals(minOf(n, 100), out.size)
                assertEquals("monotonic", out.sortedBy { it.longitude }, out)
                assertEquals("no duplicates", out.size, out.distinct().size)
            }
        }
    }

    @Test
    fun `endpoint with same longitude but different latitude is kept`() {
        val geometry = List(300) { listOf(10.0, it.toDouble()) } // constant longitude
        val out = NavigationRepositoryImpl.downsamplePolyline(geometry)
        assertEquals(299.0, out.last().latitude, 0.0)
    }
}
