package com.marquee.app.data

/** CLIP is a YouTube video, which has no box art to look up. */
enum class Kind { MOVIE, SHOW, CLIP }

/** Where a video's file comes from. FILE is already on the device and is played where it is. */
enum class Source { LINK, YOUTUBE, PLEX, FILE }

enum class State { QUEUED, RUNNING, PAUSED, FAILED, READY }

data class Title(
    val id: Long = 0,
    val kind: Kind,
    val name: String,
    val year: Int? = null,
    val overview: String = "",
    val poster: String? = null,
    val backdrop: String? = null,
    /** The metadata service's id, such as "tmdb:123". */
    val ref: String? = null,
)

data class Video(
    val id: Long = 0,
    val titleId: Long,
    val season: Int? = null,
    val episode: Int? = null,
    val name: String,
    val overview: String = "",
    val still: String? = null,
    val source: Source,
    val url: String,
    /** The Plex server's id, for PLEX. */
    val server: String? = null,
    /** A file path, or a content address for FILE. Null until the download is done. */
    val path: String? = null,
    val state: State = State.QUEUED,
    val error: String? = null,
    val size: Long = 0,
    val position: Long = 0,
    val duration: Long = 0,
    val lastPlayed: Long = 0,
    val added: Long = 0,
) {
    val watched: Boolean get() = duration > 0 && position >= duration * 95 / 100
    val started: Boolean get() = position > 10_000 && !watched
    val episodeLabel: String? get() = if (season != null && episode != null) "S$season E$episode" else null
}

data class Library(val titles: List<Title> = emptyList(), val videos: List<Video> = emptyList()) {
    fun title(id: Long) = titles.find { it.id == id }
    fun video(id: Long) = videos.find { it.id == id }
    fun videosOf(titleId: Long) = videos.filter { it.titleId == titleId }
        .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }, { it.added }))

    /** Titles with something to watch, or still on the way. */
    fun continueWatching(): List<Video> = videos.filter { it.state == State.READY && it.started }.sortedByDescending { it.lastPlayed }

    fun nextAfter(video: Video): Video? {
        if (video.episode == null) return null
        val all = videosOf(video.titleId).filter { it.state == State.READY }
        return all.getOrNull(all.indexOfFirst { it.id == video.id } + 1)
    }
}
