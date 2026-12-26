package com.marquee.app.download

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class Clip(val title: String, val channel: String?, val thumbnail: String?)

/** Saves YouTube videos as MP4, using yt-dlp. */
class YouTube(private val context: Context) {
    private var ready = false

    @Synchronized private fun prepare() {
        if (ready) return
        YoutubeDL.init(context)
        FFmpeg.init(context)
        ready = true
    }

    suspend fun describe(url: String): Clip = withContext(Dispatchers.IO) {
        prepare()
        val info = withUpdateOnFailure { YoutubeDL.getInfo(YoutubeDLRequest(url).addOption("--no-playlist")) }
        Clip(info.title ?: "YouTube video", info.uploader, info.thumbnail)
    }

    /** Downloads into [folder] and returns the finished file. */
    suspend fun download(url: String, folder: File, id: Long, maxHeight: Int, onProgress: (Progress) -> Unit): File = coroutineScope {
        val process = "youtube-$id"
        val request = YoutubeDLRequest(url)
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("-f", format(maxHeight))
            .addOption("--merge-output-format", "mp4")
            .addOption("-o", "${folder.path}/$id.%(ext)s")
        val stopper = launch {
            try {
                awaitCancellation()
            } finally {
                YoutubeDL.destroyProcessById(process)
            }
        }
        try {
            withContext(Dispatchers.IO) {
                prepare()
                withUpdateOnFailure {
                    YoutubeDL.execute(request, process) { percent, _, _ -> if (percent >= 0) onProgress(Progress((percent * 10).toLong(), 1000)) }
                }
            }
        } finally {
            stopper.cancel()
        }
        File(folder, "$id.mp4").takeIf { it.exists() } ?: throw YoutubeDLException("No MP4 was made")
    }

    suspend fun update(): String = withContext(Dispatchers.IO) {
        prepare()
        YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
        YoutubeDL.versionName(context) ?: "latest"
    }

    /** YouTube changes often, and an old yt-dlp is the usual reason for a failure. */
    private suspend fun <T> withUpdateOnFailure(work: () -> T): T = try {
        work()
    } catch (e: YoutubeDLException) {
        currentCoroutineContext().ensureActive()
        runCatching { YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE) }
        work()
    }

    companion object {
        /** H.264 with AAC first, since every phone plays that MP4 in hardware. */
        fun format(maxHeight: Int): String =
            "bv*[vcodec^=avc1][height<=$maxHeight]+ba[ext=m4a]/b[ext=mp4][height<=$maxHeight]/bv*[height<=$maxHeight]+ba/b"

        /** yt-dlp's own words, without the noise around them. */
        fun explain(error: Throwable): String {
            val line = error.message.orEmpty().lines().lastOrNull { "ERROR:" in it }?.substringAfter("ERROR:")?.trim()
            return line?.replace(Regex("""^\[[^\]]+\]\s*\S+:\s*"""), "")?.take(200) ?: "YouTube didn't give us the video"
        }
    }
}
