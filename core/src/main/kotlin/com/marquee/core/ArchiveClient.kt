package com.marquee.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

data class ArchiveItem(
    val id: String,
    val title: String,
    val year: Int?,
    val description: String,
    val posterUrl: String,
)

data class ArchiveFile(val name: String, val url: String, val sizeBytes: Long, val height: Int?)

/** Free films on the Internet Archive that are marked public domain or Creative Commons. */
class ArchiveClient(
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://archive.org/".toHttpUrl(),
) {
    fun search(text: String, page: Int = 1): List<ArchiveItem> {
        // Words only, so that what the user types can't change the query's filters.
        val words = text.replace(Regex("""[^\p{L}\p{N}' ]"""), " ").trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val query = buildString {
            append("mediatype:movies AND collection:(feature_films OR classic_tv OR short_films OR animationandcartoons OR silent_films)")
            append(" AND licenseurl:(*publicdomain* OR *creativecommons*)")
            if (words.isNotEmpty()) append(" AND title:(${words.joinToString(" AND ") { "\"$it\"" }})")
        }
        val url = base.newBuilder().addPathSegment("advancedsearch.php")
            .addQueryParameter("q", query)
            .apply { listOf("identifier", "title", "year", "description").forEach { addQueryParameter("fl[]", it) } }
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", "40")
            .addQueryParameter("page", "$page")
            .addQueryParameter("output", "json")
            .build()
        return lenientJson.decodeFromString<SearchResult>(http.getText(url)).response.docs.map {
            ArchiveItem(
                id = it.identifier,
                title = it.title.firstText() ?: it.identifier,
                year = it.year.firstText()?.take(4)?.toIntOrNull(),
                description = stripHtml(it.description.firstText().orEmpty()),
                posterUrl = base.newBuilder().addPathSegments("services/img").addPathSegment(it.identifier).build().toString(),
            )
        }
    }

    /** Video files a phone can play, best picture first. */
    fun files(itemId: String): List<ArchiveFile> {
        val url = base.newBuilder().addPathSegment("metadata").addPathSegment(itemId).build()
        return lenientJson.decodeFromString<Item>(http.getText(url)).files
            .filter { it.name.substringAfterLast('.').lowercase() in playable && it.private != "true" }
            .map {
                val link = base.newBuilder().addPathSegment("download").addPathSegment(itemId)
                    .apply { it.name.split('/').forEach { part -> addPathSegment(part) } }
                    .build()
                ArchiveFile(it.name, link.toString(), it.size?.toLongOrNull() ?: 0, it.height?.toIntOrNull()?.takeIf { h -> h > 0 })
            }
            .sortedWith(compareByDescending<ArchiveFile> { it.height ?: 0 }.thenByDescending { it.sizeBytes })
    }

    private val playable = setOf("mp4", "m4v", "mkv", "webm")

    /** The Archive returns a field as text, a number or a list, depending on the item. */
    private fun JsonElement?.firstText(): String? = when (this) {
        null, JsonNull -> null
        is JsonPrimitive -> content
        is JsonArray -> firstOrNull().firstText()
        else -> null
    }

    @Serializable private data class SearchResult(val response: Response)
    @Serializable private data class Response(val docs: List<Doc> = emptyList())

    @Serializable private data class Doc(
        val identifier: String,
        val title: JsonElement? = null,
        val year: JsonElement? = null,
        val description: JsonElement? = null,
    )

    @Serializable private data class Item(val files: List<FileEntry> = emptyList())

    @Serializable private data class FileEntry(
        val name: String,
        val size: String? = null,
        val height: String? = null,
        val private: String? = null,
    )
}
