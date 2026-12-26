package com.marquee.app.data

import com.marquee.core.NameParser
import com.marquee.core.ParsedName
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Reads a link out of whatever the person pasted or shared. */
object Links {
    private val address = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")

    fun find(text: String): HttpUrl? = address.find(text)?.value?.trimEnd(')', ']', '>', '"', '\'', ',')?.toHttpUrlOrNull()

    fun isYouTube(url: HttpUrl): Boolean = url.host in youtubeHosts

    fun fileName(url: HttpUrl): String = url.pathSegments.lastOrNull { it.isNotEmpty() } ?: url.host

    fun parse(url: HttpUrl): ParsedName = NameParser.parse(fileName(url)).let { if (it.title.isEmpty()) it.copy(title = url.host) else it }
}
