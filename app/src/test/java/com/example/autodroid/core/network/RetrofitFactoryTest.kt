package com.example.autodroid.core.network

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RetrofitFactoryTest {

    private val factory = RetrofitFactory(
        client = OkHttpClient(),
        json = Json { ignoreUnknownKeys = true }
    )

    @Test
    fun `create accepts https baseUrl with trailing slash`() {
        val retrofit = factory.create("https://api.example.com/v1/")
        assertEquals("https://api.example.com/v1/", retrofit.baseUrl().toString())
    }

    @Test
    fun `create normalizes uppercase https scheme`() {
        val retrofit = factory.create("HTTPS://api.example.com/")
        assertEquals("https://api.example.com/", retrofit.baseUrl().toString())
    }

    @Test
    fun `create rejects cleartext http baseUrl`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            factory.create("http://api.example.com/")
        }
        assertTrue(error.message.orEmpty().contains("HTTPS"))
        assertTrue(error.message.orEmpty().contains("http"))
    }

    @Test
    fun `create rejects uppercase cleartext http baseUrl`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            factory.create("HTTP://api.example.com/")
        }
        assertTrue(error.message.orEmpty().contains("HTTPS"))
    }

    @Test
    fun `create error message does not echo credentials from rejected http url`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            factory.create("http://user:s3cr3t-token@api.example.com/private/")
        }
        val message = error.message.orEmpty()
        assertFalse(message.contains("s3cr3t-token"))
        assertFalse(message.contains("user"))
    }

    @Test
    fun `create rejects https baseUrl without trailing slash`() {
        assertThrows(IllegalArgumentException::class.java) {
            factory.create("https://api.example.com/v1")
        }
    }

    @Test
    fun `create rejects malformed and non-http schemes`() {
        val invalid = listOf(
            "",
            "   ",
            "not-a-url",
            "https://",
            "ftp://example.com/",
            "file:///tmp/"
        )
        invalid.forEach { candidate ->
            assertThrows("Expected rejection for '$candidate'", IllegalArgumentException::class.java) {
                factory.create(candidate)
            }
        }
    }

    @Test
    fun `HttpUrl overload accepts local MockWebServer http url`() {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/")
            val retrofit = factory.create(baseUrl)
            assertEquals(baseUrl, retrofit.baseUrl())
        } finally {
            server.shutdown()
        }
    }
}
