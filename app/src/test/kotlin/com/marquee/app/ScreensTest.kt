package com.marquee.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.drawToBitmap
import androidx.work.testing.WorkManagerTestInitHelper
import com.marquee.app.data.Kind
import com.marquee.app.data.Links
import com.marquee.app.data.Source
import com.marquee.app.data.State
import com.marquee.app.data.Title
import com.marquee.app.data.Video
import com.marquee.app.download.Progress
import com.marquee.app.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Opens the real app with a filled library. Pictures of each screen go to build/screens. */
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    private val screen = createAndroidComposeRule<MainActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication())
            fill()
        }
    }).around(screen)

    private fun art(name: String, from: String, to: String, width: Int, height: Int): String {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.parseColor(from), Color.parseColor(to), Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawPaint(paint)
        val file = File(RuntimeEnvironment.getApplication().filesDir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return file.path
    }

    private fun fill() {
        val app = RuntimeEnvironment.getApplication().app
        val store = app.store
        val lucy = store.add(
            Title(
                kind = Kind.SHOW, name = "The Lucy Show", year = 1962, ref = "tvmaze:1",
                overview = "A widow and her divorced best friend share a house and raise their children together.",
                poster = art("p1", "#C76B4A", "#3B1E2B", 300, 450), backdrop = art("b1", "#4B6A88", "#1B2430", 1280, 720),
            ),
        )
        listOf("Lucy Waits Up for Chris", "Lucy Digs Up a Date", "Lucy Is a Referee").forEachIndexed { i, name ->
            store.add(
                Video(
                    titleId = lucy, season = 1, episode = i + 1, name = name, overview = "An episode of the first season.",
                    source = Source.LINK, url = "x", path = "/x", state = State.READY, size = 412_000_000,
                    position = longArrayOf(1_500_000, 600_000, 0)[i], duration = 1_500_000, lastPlayed = i.toLong(),
                ),
            )
        }
        val charade = store.add(Title(kind = Kind.MOVIE, name = "Charade", year = 1963, poster = art("p2", "#D9A441", "#5C2A1E", 300, 450)))
        val girl = store.add(Title(kind = Kind.MOVIE, name = "His Girl Friday", year = 1940))
        store.add(Video(titleId = girl, name = "His Girl Friday", source = Source.LINK, url = "x", path = "/y", state = State.READY, size = 1_300_000_000))
        val running = store.add(Video(titleId = charade, name = "Charade", source = Source.LINK, url = "x", state = State.RUNNING))
        app.downloads.report(running, Progress(620_000_000, 1_800_000_000, 8_400_000))
        val clip = store.add(Title(kind = Kind.CLIP, name = "Garden timelapse", overview = "Chris"))
        store.add(Video(titleId = clip, name = "Garden timelapse", source = Source.YOUTUBE, url = "x", state = State.FAILED, error = "Video unavailable"))
    }

    private fun picture(name: String) {
        screen.waitForIdle()
        Thread.sleep(400)
        screen.waitForIdle()
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        screen.runOnUiThread {
            val bitmap = screen.activity.window.decorView.drawToBitmap()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    private fun tour(device: String) {
        screen.onNodeWithText("Continue watching").assertIsDisplayed()
        picture("$device-library")
        screen.onNodeWithText("3 episodes").performClick()
        screen.onNodeWithText("Resume S1 E2").assertIsDisplayed()
        picture("$device-show")
        screen.onNodeWithContentDescription("Back").performClick()
        screen.onNodeWithText("Downloads").performClick()
        screen.onNodeWithText("Video unavailable").assertIsDisplayed()
        picture("$device-downloads")
        screen.onNodeWithText("Settings").performClick()
        screen.onNodeWithText("Sign in to Plex").assertExists()
        picture("$device-settings")
    }

    @Test @Config(qualifiers = "w384dp-h832dp-port-xxhdpi")
    fun phone() = tour("s24")

    @Test @Config(qualifiers = "w832dp-h384dp-land-xhdpi")
    fun handheld() = tour("thor")

    @Test @Config(qualifiers = "w384dp-h832dp-port-xhdpi")
    fun addingALink() {
        // The add box itself isn't opened here. A text field in any dialog never settles under Robolectric.
        RuntimeEnvironment.getApplication().app.repository.addLink(Links.find("https://youtu.be/abc")!!)
        screen.onNodeWithText("Downloads").performClick()
        screen.onNodeWithText("YouTube video").assertIsDisplayed()
        screen.onNodeWithText("Waiting to start").assertIsDisplayed()
    }
}
