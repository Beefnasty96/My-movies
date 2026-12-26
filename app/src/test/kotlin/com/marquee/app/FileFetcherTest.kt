package com.marquee.app

import com.marquee.app.download.DownloadRefused
import com.marquee.app.download.FileFetcher
import com.marquee.app.download.Progress
import com.marquee.app.download.Stopped
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class FileFetcherTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val bytes = ByteArray(700_000) { (it * 31).toByte() }
    private val fetcher = FileFetcher(OkHttpClient())
    private val part by lazy { folder.root.resolve("1.part") }

    private fun request() = Request.Builder().url(server.url("/film.mp4")).build()
    private fun fetch(stopped: () -> Boolean = { false }, seen: (Progress) -> Unit = {}) = fetcher.fetch(request(), part, stopped, seen)

    private fun serve(ranges: Boolean) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val from = request.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                return when {
                    from == null || !ranges -> MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(bytes))
                    from >= bytes.size -> MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */${bytes.size}")
                    else -> MockResponse().setResponseCode(206)
                        .setHeader("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
                        .setBody(Buffer().write(bytes, from, bytes.size - from))
                }
            }
        }
    }

    @After fun stop() = server.shutdown()

    @Test fun stopsAndCarriesOn() {
        serve(ranges = true)
        var reads = 0
        assertThrows(Stopped::class.java) { fetch(stopped = { ++reads > 3 }) }
        val had = part.length()
        assert(had in 1 until bytes.size.toLong())
        fetch()
        server.takeRequest()
        assertEquals("bytes=$had-", server.takeRequest().getHeader("Range"))
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test fun startsOverWhenTheServerCantResume() {
        serve(ranges = false)
        part.writeBytes(ByteArray(1000))
        fetch()
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test fun alreadyComplete() {
        serve(ranges = true)
        part.writeBytes(bytes)
        fetch()
        assertArrayEquals(bytes, part.readBytes())
    }

    @Test fun webPagesAreRefused() {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>"))
        assertThrows(DownloadRefused::class.java) { fetch() }
        assertFalse(part.exists())
    }

    @Test fun missingIsFinalButServerTroubleIsNot() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertThrows(DownloadRefused::class.java) { fetch() }
        server.enqueue(MockResponse().setResponseCode(503))
        assertThrows(IOException::class.java) { fetch() }
    }
}
