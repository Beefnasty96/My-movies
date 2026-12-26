package com.marquee.core

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class HttpStatusException(val code: Int, host: String) : IOException("$host answered with error $code")

/** Wikipedia turns away apps that don't name themselves. */
const val USER_AGENT = "Marquee/0.1 (Android media library)"

internal val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

/** Blocking. Call it from a background dispatcher. */
internal fun OkHttpClient.getText(url: HttpUrl): String {
    val request = Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", USER_AGENT).build()
    newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw HttpStatusException(response.code, url.host)
        return response.body?.string().orEmpty()
    }
}

internal fun stripHtml(html: String): String = html
    .replace(Regex("""<br\s*/?>|</p>""", RegexOption.IGNORE_CASE), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    .replace(Regex("""\n{3,}"""), "\n\n")
    .trim()
