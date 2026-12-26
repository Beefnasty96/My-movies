package com.marquee.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.marquee.app.download.Downloads
import com.marquee.core.ArchiveFile
import com.marquee.core.ArchiveItem
import com.marquee.core.MediaKind
import com.marquee.core.MetadataLookup
import com.marquee.core.NameParser
import com.marquee.core.PlexClient
import com.marquee.core.PlexItem
import com.marquee.core.PlexServer
import com.marquee.core.PlexVideo
import com.marquee.core.TitleMatch
import com.marquee.core.TmdbSource
import com.marquee.core.TvMazeSource
import com.marquee.core.USER_AGENT
import com.marquee.core.WikipediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.UUID

class Repository(
    private val context: Context,
    val store: Store,
    private val settings: Settings,
    private val http: OkHttpClient,
    private val downloads: Downloads,
    val plex: PlexClient,
    private val scope: CoroutineScope,
) {
    private val artFolder = File(context.filesDir, "art").apply { mkdirs() }

    private fun lookup(): MetadataLookup {
        val key = settings.prefs.value.tmdbKey
        return MetadataLookup(listOfNotNull(key.takeIf { it.isNotBlank() }?.let { TmdbSource(http, it) }, TvMazeSource(http), WikipediaSource(http)))
    }

    // Adding

    /** Starts a download from a link. Returns what it was added as. */
    fun addLink(url: HttpUrl): String {
        if (Links.isYouTube(url)) {
            val title = store.add(Title(kind = Kind.CLIP, name = "YouTube video"))
            start(Video(titleId = title, name = "YouTube video", source = Source.YOUTUBE, url = url.toString()))
            return "YouTube video"
        }
        val parsed = Links.parse(url)
        val kind = if (parsed.isEpisode) Kind.SHOW else Kind.MOVIE
        val title = findOrAdd(Title(kind = kind, name = parsed.title, year = parsed.year))
        start(
            Video(
                titleId = title, season = parsed.season, episode = parsed.episode, name = parsed.title,
                source = Source.LINK, url = url.toString(),
            ),
        )
        identifyLater(title)
        return parsed.title
    }

    fun addArchive(item: ArchiveItem, file: ArchiveFile) {
        val parsed = NameParser.parse(file.name)
        val kind = if (parsed.isEpisode) Kind.SHOW else Kind.MOVIE
        val title = findOrAdd(
            Title(kind = kind, name = NameParser.parse(item.title).title, year = item.year, overview = item.description, poster = item.posterUrl),
        )
        start(
            Video(
                titleId = title, season = parsed.season, episode = parsed.episode, name = item.title,
                source = Source.LINK, url = file.url, size = file.sizeBytes,
            ),
        )
        identifyLater(title)
    }

    fun addPlex(server: PlexServer, base: HttpUrl, item: PlexItem, video: PlexVideo) {
        val kind = if (item.kind == MediaKind.SHOW) Kind.SHOW else Kind.MOVIE
        val title = findOrAdd(
            Title(
                kind = kind, name = item.title, year = item.year, overview = item.overview,
                // Set now so that a later lookup doesn't replace what the server already knows.
                ref = item.tmdbId?.let { "tmdb:$it" } ?: "plex:${server.id}:${item.key}",
            ),
        )
        scope.launch {
            val poster = item.posterPath?.let { saveArt(plex.imageUrl(base, it, 500, 750), server.token) }
            val backdrop = item.backdropPath?.let { saveArt(plex.imageUrl(base, it, 1280, 720), server.token) }
            store.updateTitle(title) { it.copy(poster = it.poster ?: poster, backdrop = it.backdrop ?: backdrop) }
        }
        start(
            Video(
                titleId = title, season = video.season, episode = video.episode, name = video.title, overview = video.overview,
                source = Source.PLEX, url = video.partKey, server = server.id, size = video.sizeBytes,
            ),
        )
    }

    /** Adds videos already on the device. They are played from where they are. */
    suspend fun addFiles(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        uris.count { uri ->
            keepAccess(uri)
            val name = DocumentFile.fromSingleUri(context, uri)?.name ?: return@count false
            addFile(uri, name)
        }
    }

    suspend fun addFolder(tree: Uri): Int = withContext(Dispatchers.IO) {
        keepAccess(tree)
        fun walk(folder: DocumentFile): Int = folder.listFiles().sumOf { file ->
            when {
                file.isDirectory -> walk(file)
                file.type?.startsWith("video/") == true -> if (addFile(file.uri, file.name.orEmpty())) 1 else 0
                else -> 0
            }
        }
        DocumentFile.fromTreeUri(context, tree)?.let(::walk) ?: 0
    }

    private fun keepAccess(uri: Uri) = context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun addFile(uri: Uri, fileName: String): Boolean {
        if (store.library.value.videos.any { it.path == uri.toString() }) return false
        val parsed = NameParser.parse(fileName)
        val kind = if (parsed.isEpisode) Kind.SHOW else Kind.MOVIE
        val title = findOrAdd(Title(kind = kind, name = parsed.title.ifEmpty { fileName }, year = parsed.year))
        val id = store.add(
            Video(
                titleId = title, season = parsed.season, episode = parsed.episode, name = parsed.title.ifEmpty { fileName },
                source = Source.FILE, url = "", path = uri.toString(), state = State.READY, added = System.currentTimeMillis(),
            ),
        )
        identifyLater(title)
        return id > 0
    }

    private fun start(video: Video) = downloads.start(store.add(video.copy(added = System.currentTimeMillis())))

    @Synchronized private fun findOrAdd(title: Title): Long {
        fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
        val same = store.library.value.titles.find {
            it.kind == title.kind && plain(it.name) == plain(title.name) && (it.year == null || title.year == null || it.year == title.year)
        }
        return same?.id ?: store.add(title)
    }

    // Box art and details

    private fun identifyLater(titleId: Long) {
        scope.launch {
            // Without a connection the title stays as it is. "Fix match" tries again.
            runCatching { identify(titleId) }
            val poster = store.library.value.title(titleId)?.poster?.takeIf { it.startsWith("http") } ?: return@launch
            saveArt(poster)?.let { saved -> store.updateTitle(titleId) { if (it.poster == poster) it.copy(poster = saved) else it } }
        }
    }

    suspend fun identify(titleId: Long) {
        val title = store.library.value.title(titleId) ?: return
        if (title.kind == Kind.CLIP) return
        if (title.ref == null) {
            val found = search(title.kind, title.name, title.year)
            val match = found.firstOrNull { it.title.equals(title.name, ignoreCase = true) } ?: found.firstOrNull() ?: return
            apply(titleId, match)
        } else {
            fillEpisodes(titleId, title.ref)
        }
    }

    suspend fun search(kind: Kind, name: String, year: Int?): List<TitleMatch> = withContext(Dispatchers.IO) {
        lookup().search(if (kind == Kind.SHOW) MediaKind.SHOW else MediaKind.MOVIE, name, year)
    }

    suspend fun apply(titleId: Long, match: TitleMatch) = withContext(Dispatchers.IO) {
        val poster = match.posterUrl?.let { saveArt(it) }
        val backdrop = match.backdropUrl?.let { saveArt(it) }
        store.updateTitle(titleId) {
            it.copy(
                name = match.title, year = match.year ?: it.year, overview = match.overview.ifBlank { it.overview },
                poster = poster ?: it.poster, backdrop = backdrop, ref = match.ref,
            )
        }
        fillEpisodes(titleId, match.ref, replace = true)
    }

    private suspend fun fillEpisodes(titleId: Long, ref: String, replace: Boolean = false) = withContext(Dispatchers.IO) {
        val lookup = lookup()
        for (video in store.library.value.videosOf(titleId)) {
            val season = video.season ?: continue
            val episode = video.episode ?: continue
            if (!replace && video.still != null) continue
            val info = runCatching { lookup.episode(ref, season, episode) }.getOrNull() ?: continue
            val still = info.stillUrl?.let { saveArt(it) }
            store.updateVideo(video.id) {
                it.copy(name = info.title.ifBlank { it.name }, overview = info.overview.ifBlank { it.overview }, still = still ?: it.still)
            }
        }
    }

    private fun saveArt(url: String): String? = runCatching { Request.Builder().url(url).header("User-Agent", USER_AGENT).build() }.getOrNull()?.let { save(it, http) }

    private fun saveArt(url: HttpUrl, plexToken: String): String? = save(
        Request.Builder().url(url).header(PlexClient.TOKEN_HEADER, plexToken).build(),
        http.newBuilder().followRedirects(false).build(),
    )

    /** Keeps a copy, so box art shows without a connection. */
    private fun save(request: Request, client: OkHttpClient): String? = try {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val file = File(artFolder, UUID.randomUUID().toString())
            file.outputStream().use { response.body!!.byteStream().copyTo(it) }
            file.path
        }
    } catch (_: Exception) {
        null
    }

    suspend fun saveClipArt(titleId: Long, name: String, channel: String?, thumbnail: String?) = withContext(Dispatchers.IO) {
        val art = thumbnail?.let { saveArt(it) }
        store.updateTitle(titleId) { it.copy(name = name, overview = channel.orEmpty(), poster = art, backdrop = art) }
    }

    // Playing and removing

    fun saveProgress(videoId: Long, position: Long, duration: Long) {
        store.updateVideo(videoId) {
            it.copy(position = position, duration = if (duration > 0) duration else it.duration, lastPlayed = System.currentTimeMillis())
        }
    }

    fun setWatched(videoId: Long, watched: Boolean) {
        store.updateVideo(videoId) {
            if (watched) it.copy(position = maxOf(it.duration, 1), duration = maxOf(it.duration, 1)) else it.copy(position = 0)
        }
    }

    /** Deletes a download's file. For a video that was already on the device, only the library entry goes. */
    suspend fun delete(videoId: Long) = withContext(Dispatchers.IO) {
        val video = store.library.value.video(videoId) ?: return@withContext
        val title = store.library.value.title(video.titleId)
        downloads.remove(videoId)
        if (video.source != Source.FILE) video.path?.let { File(it).delete() }
        store.deleteVideo(videoId)
        val art = listOf(video.still) +
            if (store.library.value.title(video.titleId) == null) listOf(title?.poster, title?.backdrop) else emptyList()
        art.filterNotNull().map(::File).filter { it.parentFile == artFolder }.forEach { it.delete() }
    }

    fun playbackUri(video: Video): Uri? = video.path?.let { if (video.source == Source.FILE) it.toUri() else File(it).toUri() }
}
