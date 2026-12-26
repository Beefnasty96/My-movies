package com.marquee.app.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.marquee.app.R
import com.marquee.app.app
import com.marquee.app.data.Source
import com.marquee.app.data.State
import com.marquee.app.data.Video
import com.marquee.app.ui.MainActivity
import com.marquee.core.PlexClient
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.app
    private val store = app.store
    private val downloads = app.downloads
    private val videoId = inputData.getLong(VIDEO_ID, 0)

    override suspend fun doWork(): Result = slots.withPermit {
        // A paused download can be resumed before its old run has let go of the file.
        locks.getOrPut(videoId) { Mutex() }.withLock { run() }
    }

    private suspend fun run(): Result {
        val video = store.library.value.video(videoId) ?: return Result.success()
        if (video.state == State.READY || video.state == State.PAUSED) return Result.success()
        // Android refuses this when the app is in the background. The download still runs, for a shorter time.
        runCatching { setForeground(getForegroundInfo()) }
        store.updateVideo(videoId) { it.copy(state = State.RUNNING, error = null) }
        return try {
            val file = withContext(Dispatchers.IO) { if (video.source == Source.YOUTUBE) youtube(video) else file(video) }
            val kept = store.updateVideo(videoId) { it.copy(state = State.READY, path = file.path, size = file.length(), error = null) }
            if (!kept) file.delete()
            Result.success()
        } catch (e: CancellationException) {
            requeue()
            throw e
        } catch (e: Stopped) {
            requeue()
            Result.retry()
        } catch (e: YoutubeDL.CanceledException) {
            requeue()
            Result.retry()
        } catch (e: DownloadRefused) {
            fail(e.message!!)
        } catch (e: YoutubeDLException) {
            fail(YouTube.explain(e))
        } catch (e: IOException) {
            if (runAttemptCount >= 5) {
                fail("The connection kept dropping")
            } else {
                requeue()
                Result.retry()
            }
        } catch (e: Exception) {
            fail(e.message ?: "Something went wrong")
        } finally {
            downloads.report(videoId, null)
        }
    }

    /** Back in the queue, unless the person paused it. */
    private fun requeue() {
        store.updateVideo(videoId) { if (it.state == State.RUNNING) it.copy(state = State.QUEUED) else it }
    }

    private fun fail(message: String): Result {
        store.updateVideo(videoId) { it.copy(state = State.FAILED, error = message) }
        return Result.failure()
    }

    private fun file(video: Video): File {
        val part = downloads.partFile(videoId)
        val (request, client) = if (video.source == Source.PLEX) {
            val server = app.settings.prefs.value.plexServers.find { it.id == video.server }
                ?: throw DownloadRefused("Sign in to Plex again to download this")
            val url = app.plex.fileUrl(app.plex.connect(server), video.url).newBuilder().addQueryParameter("download", "1").build()
            // A redirect would carry the access token to another host.
            Request.Builder().url(url).header(PlexClient.TOKEN_HEADER, server.token).build() to app.http.newBuilder().followRedirects(false).build()
        } else {
            Request.Builder().url(video.url).build() to app.http
        }
        val serverName = FileFetcher(client).fetch(request, part, { isStopped }) { downloads.report(videoId, it) }
        val extension = extensionOf(serverName) ?: extensionOf(request.url.pathSegments.last()) ?: "mp4"
        val done = File(downloads.folder, "$videoId.$extension")
        if (!part.renameTo(done)) throw DownloadRefused("Couldn't save the file")
        return done
    }

    private suspend fun youtube(video: Video): File {
        val clip = app.youtube.describe(video.url)
        app.repository.saveClipArt(video.titleId, clip.title, clip.channel, clip.thumbnail)
        store.updateVideo(videoId) { it.copy(name = clip.title) }
        return app.youtube.download(video.url, downloads.folder, videoId, app.settings.prefs.value.youtubeHeight) {
            downloads.report(videoId, it)
        }
    }

    private fun extensionOf(name: String?): String? =
        name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(store.library.value.video(videoId)?.name ?: "Downloading")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val notificationId = videoId.toInt()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val VIDEO_ID = "video"
        private const val CHANNEL = "downloads"
        private val slots = Semaphore(2)
        private val locks = ConcurrentHashMap<Long, Mutex>()
    }
}
