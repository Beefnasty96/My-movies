package com.marquee.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.marquee.app.data.Kind
import com.marquee.app.data.Links
import com.marquee.app.data.Source
import com.marquee.app.data.State
import com.marquee.app.data.Store
import com.marquee.app.data.Title
import com.marquee.app.data.Video
import com.marquee.app.download.DownloadWorker
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DownloadFlowTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val app = context.app

    @Before fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())

    private fun run(id: Long): Result = runBlocking {
        TestListenableWorkerBuilder<DownloadWorker>(context).setInputData(workDataOf(DownloadWorker.VIDEO_ID to id)).build().doWork()
    }

    private fun queued(url: String): Long {
        val title = app.store.add(Title(kind = Kind.MOVIE, name = "Charade"))
        return app.store.add(Video(titleId = title, name = "Charade", source = Source.LINK, url = url))
    }

    @Test fun downloadsThenDeletes() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "video/x-matroska").setHeader("Content-Disposition", "attachment; filename=\"Charade.mkv\"").setBody("film"))
            val id = queued(server.url("/get?id=1").toString())
            assertEquals(Result.success(), run(id))
            val video = app.store.library.value.video(id)!!
            assertEquals(State.READY, video.state)
            assertTrue(video.path!!.endsWith(".mkv"))
            assertEquals("film", File(video.path!!).readText())
            runBlocking { app.repository.delete(id) }
            assertFalse(File(video.path!!).exists())
            assertTrue(app.store.library.value.titles.isEmpty())
        }
    }

    @Test fun refusalIsShown() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            val id = queued(server.url("/a.mp4").toString())
            assertEquals(Result.failure(), run(id))
            assertEquals("The server didn't allow this download", app.store.library.value.video(id)!!.error)
        }
    }

    @Test fun droppedConnectionGoesBackInTheQueue() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            val id = queued(server.url("/a.mp4").toString())
            assertEquals(Result.retry(), run(id))
            assertEquals(State.QUEUED, app.store.library.value.video(id)!!.state)
        }
    }

    @Test fun pausedWorkDoesNothing() {
        val id = queued("http://localhost:1/a.mp4")
        app.downloads.pause(id)
        assertEquals(Result.success(), run(id))
        assertEquals(State.PAUSED, app.store.library.value.video(id)!!.state)
    }

    @Test fun libraryOutlivesTheApp() {
        val id = queued("http://localhost:1/b.mp4")
        app.repository.saveProgress(id, 60_000, 600_000)
        app.store.close()
        val again = Store(context).library.value.video(id)!!
        assertEquals(60_000, again.position)
        assertTrue(again.started)
    }

    @Test fun links() {
        assertTrue(Links.isYouTube(Links.find("Look at this https://youtu.be/abc?si=1 now")!!))
        assertFalse(Links.isYouTube(Links.find("https://youtube.com.evil.example/x")!!))
        assertNull(Links.find("no link here"))
        val parsed = Links.parse(Links.find("https://nas.local/tv/The%20Lucy%20Show%20S01E02.mkv")!!)
        assertEquals("The Lucy Show" to 2, parsed.title to parsed.episode)
    }
}
