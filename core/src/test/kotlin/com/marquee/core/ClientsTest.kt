package com.marquee.core

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientsTest {
    private val server = MockWebServer().apply { start() }
    private val http = OkHttpClient()
    private fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @AfterTest fun stop() = server.shutdown()

    @Test fun tmdbRetriesWithoutTheYear() {
        reply("""{"results":[]}""")
        reply("""{"results":[{"id":4808,"title":"Charade","release_date":"1963-12-01","overview":"o","poster_path":"/p.jpg","backdrop_path":null}]}""")
        val match = TmdbSource(http, "KEY", server.url("/3/")).search(MediaKind.MOVIE, "Charade", 1964).single()
        assertEquals("tmdb:4808", match.ref)
        assertEquals(1963, match.year)
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", match.posterUrl)
        assertNull(match.backdropUrl)
        assertEquals("1964", server.takeRequest().requestUrl!!.queryParameter("year"))
        assertNull(server.takeRequest().requestUrl!!.queryParameter("year"))
    }

    @Test fun badTmdbKeyFallsBackToTvMaze() {
        reply("{}", 401)
        reply("""[{"score":1,"show":{"id":7,"name":"Dragnet","premiered":"1951-12-16","summary":"<p>Joe &amp; Frank</p>","image":null}}]""")
        val lookup = MetadataLookup(listOf(TmdbSource(http, "bad", server.url("/3/")), TvMazeSource(http, server.url("/"))))
        val match = lookup.search(MediaKind.SHOW, "Dragnet", null).single()
        assertEquals("tvmaze:7", match.ref)
        assertEquals("Joe & Frank", match.overview)
    }

    @Test fun badTmdbKeyIsReportedForMovies() {
        reply("{}", 401)
        val lookup = MetadataLookup(listOf(TmdbSource(http, "bad", server.url("/3/")), TvMazeSource(http, server.url("/"))))
        assertEquals(401, assertFailsWith<HttpStatusException> { lookup.search(MediaKind.MOVIE, "Charade", null) }.code)
    }

    @Test fun missingEpisodeIsNull() {
        reply("", 404)
        assertNull(TvMazeSource(http, server.url("/")).episode("tvmaze:7", 1, 99))
    }

    @Test fun archiveSearchKeepsItsLicenceFilter() {
        reply("""{"response":{"docs":[{"identifier":"a_1","title":["Charade","x"],"year":1963,"description":"<b>Hi</b>"},{"identifier":"b"}]}}""")
        val items = ArchiveClient(http, server.url("/")).search("charade) OR (mediatype:*")
        assertEquals(listOf("Charade", "b"), items.map { it.title })
        assertEquals(1963, items[0].year)
        val query = server.takeRequest().requestUrl!!.queryParameter("q")!!
        assertTrue("licenseurl:(*publicdomain* OR *creativecommons*)" in query)
        assertTrue(query.endsWith("""title:("charade" AND "OR" AND "mediatype")"""), query)
    }

    @Test fun archiveFilesAreFilteredSortedAndEncoded() {
        reply("""{"files":[{"name":"a.mp4","size":"10","height":"480"},{"name":"dir/big #1.mp4","size":"99","height":"1080"},{"name":"x.avi","size":"5"},{"name":"locked.mp4","private":"true"}]}""")
        val files = ArchiveClient(http, server.url("/")).files("item")
        assertEquals(listOf("dir/big #1.mp4", "a.mp4"), files.map { it.name })
        assertTrue(files[0].url.endsWith("/download/item/dir/big%20%231.mp4"), files[0].url)
    }
}
