package com.example.autodroid.feature.weather.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WikipediaUrlsTest {
    @Test
    fun `spaces become underscores and plus is encoded`() {
        assertEquals("https://en.wikipedia.org/wiki/Rio_de_Janeiro", WikipediaUrls.articleUrl(" Rio de Janeiro "))
        assertEquals("https://en.wikipedia.org/wiki/C%2B%2B", WikipediaUrls.articleUrl("C++"))
    }

    @Test
    fun `blank is null`() {
        assertNull(WikipediaUrls.articleUrl("  "))
        assertNull(WikipediaUrls.articleUrl(null))
    }
}
