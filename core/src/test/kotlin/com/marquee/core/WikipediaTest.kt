package com.marquee.core

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals

class WikipediaTest {
    @Test fun keepsFilmsAndPutsTheRightOneFirst() = MockWebServer().use { server ->
        server.enqueue(
            MockResponse().setBody(
                """{"query":{"pages":[
                {"pageid":1,"title":"Stanley Donen","index":1,"description":"American film director (1924–2019)"},
                {"pageid":2,"title":"The Truth About Charlie","index":2,"description":"2002 film by Jonathan Demme"},
                {"pageid":3,"title":"Charade (1963 film)","index":3,"description":"1963 film by Stanley Donen","extract":"Charade is a film.","thumbnail":{"source":"https://img/p.jpg"}},
                {"pageid":4,"title":"Charade (1953 film)","index":4,"description":"1953 film"}]}}""",
            ),
        )
        val found = WikipediaSource(OkHttpClient(), server.url("/w/api.php")).search(MediaKind.MOVIE, "charade", 1963)
        assertEquals(listOf("wikipedia:3", "wikipedia:4", "wikipedia:2"), found.map { it.ref })
        assertEquals("Charade", found[0].title)
        assertEquals("https://img/p.jpg", found[0].posterUrl)
    }
}
