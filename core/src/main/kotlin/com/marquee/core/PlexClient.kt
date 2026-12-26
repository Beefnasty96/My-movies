package com.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PlexPin(val id: Long, val code: String)

/** A server the signed-in person owns, or one its owner shared with them. */
@Serializable
data class PlexServer(
    val id: String,
    val name: String,
    val owned: Boolean,
    val token: String,
    /** Encrypted addresses only, in the order to try them. */
    val addresses: List<String>,
)

data class PlexSection(val key: String, val title: String, val kind: MediaKind)

data class PlexItem(
    val key: String,
    val kind: MediaKind,
    val title: String,
    val year: Int?,
    val overview: String,
    val posterPath: String?,
    val backdropPath: String?,
    val tmdbId: String?,
)

/** A movie file or an episode file. */
data class PlexVideo(
    val title: String,
    val overview: String,
    val season: Int?,
    val episode: Int?,
    val stillPath: String?,
    val partKey: String,
    val fileName: String,
    val sizeBytes: Long,
)

data class PlexVideos(val videos: List<PlexVideo>, val mayDownload: Boolean)

class PlexClient(
    http: OkHttpClient,
    private val clientId: String,
    private val plexTv: HttpUrl = "https://plex.tv/".toHttpUrl(),
) {
    // A redirect would carry the access token to another host.
    private val http = http.newBuilder().followRedirects(false).build()
    private val probe = this.http.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()

    fun createPin(): PlexPin {
        val body = FormBody.Builder().add("strong", "true").build()
        val pin = lenientJson.decodeFromString<Pin>(
            send(this.http, request(plexTv.newBuilder().addPathSegments("api/v2/pins").build(), null).post(body).build()),
        )
        return PlexPin(pin.id, pin.code)
    }

    /** The page on Plex's own site where the person signs in. */
    fun signInUrl(pin: PlexPin): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        return "https://app.plex.tv/auth#?clientID=${enc(clientId)}&code=${enc(pin.code)}&context%5Bdevice%5D%5Bproduct%5D=$PRODUCT"
    }

    /** The account token, or null while the person hasn't finished signing in. */
    fun checkPin(pin: PlexPin): String? {
        val url = plexTv.newBuilder().addPathSegments("api/v2/pins/${pin.id}").addQueryParameter("code", pin.code).build()
        return lenientJson.decodeFromString<Pin>(get(url, null)).authToken?.takeIf { it.isNotBlank() }
    }

    fun servers(accountToken: String): List<PlexServer> {
        val url = plexTv.newBuilder().addPathSegments("api/v2/resources")
            .addQueryParameter("includeHttps", "1").addQueryParameter("includeRelay", "1").build()
        return lenientJson.decodeFromString<List<Resource>>(get(url, accountToken))
            .filter { "server" in it.provides.split(',') && it.accessToken != null }
            .map { server ->
                PlexServer(
                    id = server.clientIdentifier,
                    name = server.name,
                    owned = server.owned,
                    token = server.accessToken!!,
                    addresses = server.connections
                        .filter { it.uri.startsWith("https://") }
                        .sortedWith(compareBy({ it.relay }, { !it.local }))
                        .map { it.uri },
                )
            }
    }

    /** The first address that answers. Home addresses only answer on the same network. */
    fun connect(server: PlexServer): HttpUrl {
        for (address in server.addresses) {
            val base = address.trimEnd('/').plus("/").toHttpUrl()
            try {
                val identity = lenientJson.decodeFromString<Container>(
                    send(probe, request(base.newBuilder().addPathSegment("identity").build(), null).build()),
                )
                if (identity.container.machineIdentifier == server.id) return base
            } catch (_: Exception) {
                // Try the next address.
            }
        }
        throw IOException("${server.name} isn't reachable right now")
    }

    fun sections(base: HttpUrl, server: PlexServer): List<PlexSection> =
        container(base, server, "library/sections").directory.mapNotNull {
            when (it.type) {
                "movie" -> PlexSection(it.key, it.title, MediaKind.MOVIE)
                "show" -> PlexSection(it.key, it.title, MediaKind.SHOW)
                else -> null
            }
        }

    fun items(base: HttpUrl, server: PlexServer, section: PlexSection, start: Int, count: Int = 100): List<PlexItem> {
        val url = base.newBuilder().addPathSegments("library/sections/${section.key}/all")
            .addQueryParameter("type", if (section.kind == MediaKind.MOVIE) "1" else "2")
            .addQueryParameter("includeGuids", "1")
            .addQueryParameter("sort", "titleSort")
            .build()
        val request = request(url, server.token)
            .header("X-Plex-Container-Start", "$start").header("X-Plex-Container-Size", "$count").build()
        return lenientJson.decodeFromString<Container>(send(http, request)).container.metadata.map {
            PlexItem(
                key = it.ratingKey,
                kind = section.kind,
                title = it.title,
                year = it.year,
                overview = it.summary.orEmpty(),
                posterPath = it.thumb,
                backdropPath = it.art,
                tmdbId = it.guids.firstOrNull { guid -> guid.id.startsWith("tmdb://") }?.id?.removePrefix("tmdb://"),
            )
        }
    }

    fun videos(base: HttpUrl, server: PlexServer, item: PlexItem): PlexVideos {
        val path = "library/metadata/${item.key}" + if (item.kind == MediaKind.SHOW) "/allLeaves" else ""
        val found = container(base, server, path)
        val videos = found.metadata.mapNotNull { meta ->
            val part = meta.media.firstOrNull()?.parts?.firstOrNull() ?: return@mapNotNull null
            PlexVideo(
                title = meta.title,
                overview = meta.summary.orEmpty(),
                season = meta.parentIndex.takeIf { item.kind == MediaKind.SHOW },
                episode = meta.index.takeIf { item.kind == MediaKind.SHOW },
                stillPath = meta.thumb.takeIf { item.kind == MediaKind.SHOW },
                partKey = part.key,
                fileName = part.file?.substringAfterLast('/')?.substringAfterLast('\\') ?: "${meta.title}.${part.container ?: "mkv"}",
                sizeBytes = part.size ?: 0,
            )
        }
        // The owner decides whether people they share with may download.
        return PlexVideos(videos, server.owned || found.allowSync == true)
    }

    fun fileUrl(base: HttpUrl, partKey: String): HttpUrl =
        requireNotNull(base.resolve(partKey)).also { require(it.host == base.host) { "Unexpected address" } }

    fun imageUrl(base: HttpUrl, path: String, width: Int, height: Int): HttpUrl =
        base.newBuilder().addPathSegments("photo/:/transcode")
            .addQueryParameter("url", path)
            .addQueryParameter("width", "$width").addQueryParameter("height", "$height")
            .addQueryParameter("minSize", "1").build()

    private fun container(base: HttpUrl, server: PlexServer, path: String) =
        lenientJson.decodeFromString<Container>(get(base.newBuilder().addPathSegments(path).build(), server.token)).container

    private fun get(url: HttpUrl, token: String?) = send(http, request(url, token).build())

    private fun request(url: HttpUrl, token: String?) = Request.Builder().url(url)
        .header("Accept", "application/json")
        .header("X-Plex-Product", PRODUCT)
        .header("X-Plex-Client-Identifier", clientId)
        .apply { if (token != null) header(TOKEN_HEADER, token) }

    private fun send(client: OkHttpClient, request: Request): String = client.newCall(request).execute().use {
        if (!it.isSuccessful) throw HttpStatusException(it.code, request.url.host)
        it.body?.string().orEmpty()
    }

    companion object {
        const val TOKEN_HEADER = "X-Plex-Token"
        private const val PRODUCT = "Marquee"
    }

    @Serializable private data class Pin(val id: Long, val code: String, val authToken: String? = null)

    @Serializable private data class Resource(
        val name: String,
        val clientIdentifier: String,
        val provides: String = "",
        val owned: Boolean = false,
        val accessToken: String? = null,
        val connections: List<Connection> = emptyList(),
    )

    @Serializable private data class Connection(val uri: String, val local: Boolean = false, val relay: Boolean = false)

    @Serializable private data class Container(@SerialName("MediaContainer") val container: Body)

    @Serializable private data class Body(
        val machineIdentifier: String? = null,
        val allowSync: Boolean? = null,
        @SerialName("Directory") val directory: List<Directory> = emptyList(),
        @SerialName("Metadata") val metadata: List<Meta> = emptyList(),
    )

    @Serializable private data class Directory(val key: String, val type: String = "", val title: String = "")

    @Serializable private data class Meta(
        val ratingKey: String,
        val title: String = "",
        val year: Int? = null,
        val summary: String? = null,
        val thumb: String? = null,
        val art: String? = null,
        val index: Int? = null,
        val parentIndex: Int? = null,
        @SerialName("Guid") val guids: List<Guid> = emptyList(),
        @SerialName("Media") val media: List<Media> = emptyList(),
    )

    @Serializable private data class Guid(val id: String)
    @Serializable private data class Media(@SerialName("Part") val parts: List<Part> = emptyList())
    @Serializable private data class Part(val key: String, val file: String? = null, val size: Long? = null, val container: String? = null)
}
