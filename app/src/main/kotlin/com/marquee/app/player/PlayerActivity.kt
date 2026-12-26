package com.marquee.app.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.PlayerView
import com.marquee.app.app
import com.marquee.app.data.Video
import com.marquee.core.PlexClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plays a video from the library, or streams one from a Plex server. */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var session: MediaSession
    private var video: Video? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        val server = app.settings.prefs.value.plexServers.find { it.id == intent.getStringExtra(SERVER) }
        val web = OkHttpDataSource.Factory(app.http.newBuilder().followRedirects(server == null).build())
        if (server != null) web.setDefaultRequestProperties(mapOf(PlexClient.TOKEN_HEADER to server.token))
        val renderers = DefaultRenderersFactory(this).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, web)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        session = MediaSession.Builder(this, player).build()
        view = PlayerView(this).apply {
            player = this@PlayerActivity.player
            setShowSubtitleButton(true)
            setShowNextButton(false)
            setShowPreviousButton(false)
            keepScreenOn = true
        }
        setContentView(view)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) finished()
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@PlayerActivity, "This video can't be played (${error.errorCodeName})", Toast.LENGTH_LONG).show()
            }
        })

        val id = savedInstanceState?.getLong(VIDEO) ?: intent.getLongExtra(VIDEO, 0)
        if (id != 0L) {
            app.store.library.value.video(id)?.let(::open) ?: finish()
        } else if (server != null) {
            lifecycleScope.launch {
                val url = runCatching {
                    withContext(Dispatchers.IO) { app.plex.fileUrl(app.plex.connect(server), intent.getStringExtra(PART)!!) }
                }.getOrNull()
                if (url == null) {
                    Toast.makeText(this@PlayerActivity, "${server.name} isn't reachable right now", Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    play(MediaItem.Builder().setUri(url.toString()).setMediaMetadata(named(intent.getStringExtra(NAME).orEmpty())).build(), 0)
                }
            }
        } else {
            finish()
        }

        lifecycleScope.launch {
            while (true) {
                delay(5_000)
                if (player.isPlaying) save()
            }
        }
    }

    private fun open(next: Video) {
        val uri = app.repository.playbackUri(next) ?: return finish()
        video = next
        val title = app.store.library.value.title(next.titleId)?.name.orEmpty()
        val name = listOfNotNull(title, next.episodeLabel, next.name.takeIf { it != title }).joinToString("  ")
        play(MediaItem.Builder().setUri(uri).setMediaMetadata(named(name)).build(), if (next.watched) 0 else next.position)
    }

    private fun named(name: String) = MediaMetadata.Builder().setTitle(name).build()

    private fun play(item: MediaItem, from: Long) {
        player.setMediaItem(item, from)
        player.prepare()
        player.play()
    }

    private fun finished() {
        save()
        val next = video?.let { app.store.library.value.nextAfter(it) }
        if (next != null) open(next) else finish()
    }

    private fun save() {
        val id = video?.id ?: return
        if (player.playbackState == Player.STATE_IDLE) return
        app.repository.saveProgress(id, player.currentPosition, player.duration.coerceAtLeast(0))
    }

    /** Buttons on a handheld or a remote. The rest go to the player's own controls. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action: (() -> Unit)? = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L2 -> player::seekBack
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2 -> player::seekForward
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_START -> ({ player.playWhenReady = !player.playWhenReady })
            KeyEvent.KEYCODE_BUTTON_A ->
                if (view.isControllerFullyVisible) null else ({ player.playWhenReady = !player.playWhenReady })
            else -> null
        }
        if (action == null) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            action()
            view.showController()
        }
        return true
    }

    override fun onUserLeaveHint() {
        if (player.isPlaying) {
            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        video?.let { outState.putLong(VIDEO, it.id) }
    }

    override fun onStop() {
        super.onStop()
        save()
        player.pause()
    }

    override fun onDestroy() {
        session.release()
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val VIDEO = "video"
        private const val SERVER = "server"
        private const val PART = "part"
        private const val NAME = "name"

        fun library(context: Context, videoId: Long) = Intent(context, PlayerActivity::class.java).putExtra(VIDEO, videoId)

        fun plex(context: Context, serverId: String, partKey: String, name: String) =
            Intent(context, PlayerActivity::class.java).putExtra(SERVER, serverId).putExtra(PART, partKey).putExtra(NAME, name)
    }
}
