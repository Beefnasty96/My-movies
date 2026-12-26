package com.marquee.app.download

import android.content.Context
import android.os.Environment
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.marquee.app.data.Settings
import com.marquee.app.data.State
import com.marquee.app.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.TimeUnit

/** [total] is 0 while the size isn't known. */
data class Progress(val done: Long, val total: Long, val bytesPerSecond: Long = 0) {
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

class Downloads(private val context: Context, private val store: Store, private val settings: Settings) {
    private val live = MutableStateFlow<Map<Long, Progress>>(emptyMap())
    val progress: StateFlow<Map<Long, Progress>> = live

    /** The app's own folder on shared storage. Android removes it with the app. */
    val folder: File by lazy {
        (context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(context.filesDir, "movies")).apply { mkdirs() }
    }

    fun partFile(videoId: Long) = File(folder, "$videoId.part")

    /** Starts, resumes or retries. */
    fun start(videoId: Long) {
        store.updateVideo(videoId) { it.copy(state = State.QUEUED, error = null) }
        val network = if (settings.prefs.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val work = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.VIDEO_ID to videoId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(videoId), ExistingWorkPolicy.REPLACE, work)
    }

    fun pause(videoId: Long) {
        store.updateVideo(videoId) { it.copy(state = State.PAUSED) }
        WorkManager.getInstance(context).cancelUniqueWork(workName(videoId))
    }

    /** Stops the download and deletes what it has so far. */
    fun remove(videoId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(videoId))
        report(videoId, null)
        folder.listFiles { file -> file.name.startsWith("$videoId.") }?.forEach { it.delete() }
    }

    fun report(videoId: Long, progress: Progress?) = live.update { if (progress == null) it - videoId else it + (videoId to progress) }

    private fun workName(videoId: Long) = "video-$videoId"
}
