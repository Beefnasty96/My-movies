package com.marquee.app.download

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** A failure that trying again won't fix. The message is shown to the person. */
class DownloadRefused(message: String) : Exception(message)

class Stopped : IOException("Stopped")

/** Downloads one file, carrying on from a partial one when the server allows it. */
class FileFetcher(private val http: OkHttpClient) {
    /** Returns the file name the server gave, if any. */
    fun fetch(request: Request, part: File, stopped: () -> Boolean, onProgress: (Progress) -> Unit): String? {
        val have = part.length()
        val call = request.newBuilder()
            // Otherwise a compressed answer would make sizes and resuming wrong.
            .header("Accept-Encoding", "identity")
            .apply { if (have > 0) header("Range", "bytes=$have-") }
            .build()
        http.newCall(call).execute().use { response ->
            if (response.code == 416 && have > 0) {
                val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                if (total == have) return null
                part.delete()
                throw IOException("The file changed on the server")
            }
            check(response)
            val resumed = response.code == 206 && response.header("Content-Range")?.startsWith("bytes $have-") == true
            if (response.code == 206 && !resumed) {
                part.delete()
                throw IOException("The server sent the wrong part of the file")
            }
            val start = if (resumed) have else 0L
            val body = response.body ?: throw IOException("Empty answer")
            val total = body.contentLength().let { if (it >= 0) start + it else 0L }
            val room = part.parentFile!!.usableSpace
            if (total - start > room && room > 0) throw DownloadRefused("Not enough free space on this device")

            FileOutputStream(part, resumed).use { out ->
                val input = body.byteStream()
                val buffer = ByteArray(128 * 1024)
                var done = start
                var lastTime = System.nanoTime()
                var lastDone = done
                onProgress(Progress(done, total))
                while (true) {
                    if (stopped()) throw Stopped()
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    val elapsed = System.nanoTime() - lastTime
                    if (elapsed > 700_000_000) {
                        onProgress(Progress(done, total, (done - lastDone) * 1_000_000_000 / elapsed))
                        lastTime = System.nanoTime()
                        lastDone = done
                    }
                }
                if (total > 0 && done != total) throw IOException("The connection dropped")
                onProgress(Progress(done, done))
            }
            return response.header("Content-Disposition")?.let(::nameFrom)
        }
    }

    private fun check(response: Response) {
        when (response.code) {
            200, 206 -> Unit
            401, 403 -> throw DownloadRefused("The server didn't allow this download")
            404, 410 -> throw DownloadRefused("The file isn't there any more")
            in 300..499 -> if (response.code != 408 && response.code != 429) {
                throw DownloadRefused("The server refused with error ${response.code}")
            } else {
                throw IOException("Busy")
            }
            else -> throw IOException("The server had a problem (${response.code})")
        }
        val type = response.body?.contentType()
        if (type != null && (type.type == "text" || type.subtype == "json" || type.subtype.contains("mpegurl", ignoreCase = true))) {
            throw DownloadRefused("That link opens a page, not a video file")
        }
    }

    private fun nameFrom(disposition: String): String? =
        Regex("""filename\s*=\s*"?([^";]+)"?""").find(disposition)?.groupValues?.get(1)?.trim()
}
