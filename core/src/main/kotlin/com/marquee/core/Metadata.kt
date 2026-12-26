package com.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

enum class MediaKind { MOVIE, SHOW }

/** One candidate from a metadata service. [ref] is "tmdb:123" or "tvmaze:123". */
data class TitleMatch(
    val ref: String,
    val kind: MediaKind,
    val title: String,
    val year: Int?,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
)

data class EpisodeInfo(val title: String, val overview: String, val stillUrl: String?)

interface MetadataSource {
    fun search(kind: MediaKind, title: String, year: Int?): List<TitleMatch>
    fun episode(ref: String, season: Int, episode: Int): EpisodeInfo?
}

/** Movies and TV. Needs the user's own free API key. */
class TmdbSource(
    private val http: OkHttpClient,
    private val apiKey: String,
    private val base: HttpUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
) : MetadataSource {

    override fun search(kind: MediaKind, title: String, year: Int?): List<TitleMatch> {
        val found = query(kind, title, year)
        // Release years differ between countries, so look again without the year.
        return if (found.isEmpty() && year != null) query(kind, title, null) else found
    }

    private fun query(kind: MediaKind, title: String, year: Int?): List<TitleMatch> {
        val movie = kind == MediaKind.MOVIE
        val url = base.newBuilder()
            .addPathSegments(if (movie) "search/movie" else "search/tv")
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("query", title)
            .apply { if (year != null) addQueryParameter(if (movie) "year" else "first_air_date_year", "$year") }
            .build()
        return lenientJson.decodeFromString<Page>(http.getText(url)).results.map {
            TitleMatch(
                ref = "tmdb:${it.id}",
                kind = kind,
                title = it.title ?: it.name ?: title,
                year = (it.releaseDate ?: it.firstAirDate)?.take(4)?.toIntOrNull(),
                overview = it.overview.orEmpty(),
                posterUrl = image("w500", it.posterPath),
                backdropUrl = image("w1280", it.backdropPath),
            )
        }
    }

    override fun episode(ref: String, season: Int, episode: Int): EpisodeInfo? {
        val id = ref.idFor("tmdb") ?: return null
        val url = base.newBuilder()
            .addPathSegments("tv/$id/season/$season/episode/$episode")
            .addQueryParameter("api_key", apiKey)
            .build()
        val body = try {
            http.getText(url)
        } catch (e: HttpStatusException) {
            if (e.code == 404) return null else throw e
        }
        val found = lenientJson.decodeFromString<Episode>(body)
        return EpisodeInfo(found.name.orEmpty(), found.overview.orEmpty(), image("w300", found.stillPath))
    }

    private fun image(size: String, path: String?) = path?.let { "https://image.tmdb.org/t/p/$size$it" }

    @Serializable private data class Page(val results: List<Result> = emptyList())

    @Serializable private data class Result(
        val id: Long,
        val title: String? = null,
        val name: String? = null,
        val overview: String? = null,
        @SerialName("release_date") val releaseDate: String? = null,
        @SerialName("first_air_date") val firstAirDate: String? = null,
        @SerialName("poster_path") val posterPath: String? = null,
        @SerialName("backdrop_path") val backdropPath: String? = null,
    )

    @Serializable private data class Episode(
        val name: String? = null,
        val overview: String? = null,
        @SerialName("still_path") val stillPath: String? = null,
    )
}

/** TV only, but works without a key. */
class TvMazeSource(
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://api.tvmaze.com/".toHttpUrl(),
) : MetadataSource {

    override fun search(kind: MediaKind, title: String, year: Int?): List<TitleMatch> {
        if (kind != MediaKind.SHOW) return emptyList()
        val url = base.newBuilder().addPathSegments("search/shows").addQueryParameter("q", title).build()
        val all = lenientJson.decodeFromString<List<Hit>>(http.getText(url)).map { it.show }.map {
            TitleMatch(
                ref = "tvmaze:${it.id}",
                kind = MediaKind.SHOW,
                title = it.name,
                year = it.premiered?.take(4)?.toIntOrNull(),
                overview = stripHtml(it.summary.orEmpty()),
                posterUrl = it.image?.original ?: it.image?.medium,
                backdropUrl = null,
            )
        }
        return if (year == null) all else all.sortedByDescending { it.year == year }
    }

    override fun episode(ref: String, season: Int, episode: Int): EpisodeInfo? {
        val id = ref.idFor("tvmaze") ?: return null
        val url = base.newBuilder()
            .addPathSegments("shows/$id/episodebynumber")
            .addQueryParameter("season", "$season")
            .addQueryParameter("number", "$episode")
            .build()
        val body = try {
            http.getText(url)
        } catch (e: HttpStatusException) {
            if (e.code == 404) return null else throw e
        }
        val found = lenientJson.decodeFromString<Episode>(body)
        return EpisodeInfo(found.name.orEmpty(), stripHtml(found.summary.orEmpty()), found.image?.medium)
    }

    @Serializable private data class Hit(val show: Show)
    @Serializable private data class Image(val medium: String? = null, val original: String? = null)

    @Serializable private data class Show(
        val id: Long,
        val name: String,
        val premiered: String? = null,
        val summary: String? = null,
        val image: Image? = null,
    )

    @Serializable private data class Episode(
        val name: String? = null,
        val summary: String? = null,
        val image: Image? = null,
    )
}

/** Movies, without a key. Takes posters and introductions from English Wikipedia's film articles. */
class WikipediaSource(
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://en.wikipedia.org/w/api.php".toHttpUrl(),
) : MetadataSource {

    override fun search(kind: MediaKind, title: String, year: Int?): List<TitleMatch> {
        if (kind != MediaKind.MOVIE) return emptyList()
        val url = base.newBuilder()
            .addQueryParameter("action", "query").addQueryParameter("format", "json").addQueryParameter("formatversion", "2")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrsearch", listOfNotNull(title, year, "film").joinToString(" "))
            .addQueryParameter("gsrlimit", "10")
            .addQueryParameter("prop", "pageimages|extracts|description")
            .addQueryParameter("piprop", "thumbnail").addQueryParameter("pithumbsize", "500").addQueryParameter("pilimit", "10")
            // Most posters are used under fair use, which is left out by default.
            .addQueryParameter("pilicense", "any")
            .addQueryParameter("exintro", "1").addQueryParameter("explaintext", "1").addQueryParameter("exlimit", "10")
            .build()
        val films = lenientJson.decodeFromString<Answer>(http.getText(url)).query?.pages.orEmpty()
            // "1963 film by Stanley Donen" is a film. "American film actor" and "Film series" are not.
            .mapNotNull { page -> filmYear.find(page.description.orEmpty())?.let { page to it.groupValues[1].toInt() } }
            .sortedBy { it.first.index }
            .map { (page, made) ->
                TitleMatch(
                    ref = "wikipedia:${page.pageid}",
                    kind = MediaKind.MOVIE,
                    title = page.title.replace(disambiguation, ""),
                    year = made,
                    overview = page.extract.orEmpty().trim(),
                    posterUrl = page.thumbnail?.source,
                    backdropUrl = null,
                )
            }
        val exact = { match: TitleMatch -> plain(match.title) == plain(title) }
        return films.sortedWith(compareByDescending(exact).thenBy { if (year == null) 0 else kotlin.math.abs((it.year ?: 0) - year) })
    }

    override fun episode(ref: String, season: Int, episode: Int): EpisodeInfo? = null

    private fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
    private val filmYear = Regex("""\b((?:18|19|20)\d{2})\b.*\bfilm\b""", RegexOption.IGNORE_CASE)
    private val disambiguation = Regex("""\s*\([^)]*film[^)]*\)$""", RegexOption.IGNORE_CASE)

    @Serializable private data class Answer(val query: Query? = null)
    @Serializable private data class Query(val pages: List<Page> = emptyList())
    @Serializable private data class Thumbnail(val source: String)

    @Serializable private data class Page(
        val pageid: Long,
        val title: String,
        val index: Int = 0,
        val description: String? = null,
        val extract: String? = null,
        val thumbnail: Thumbnail? = null,
    )
}

/** Asks each source in turn and keeps the first one that knows the title. */
class MetadataLookup(private val sources: List<MetadataSource>) {
    fun search(kind: MediaKind, title: String, year: Int?): List<TitleMatch> {
        var failure: Exception? = null
        for (source in sources) {
            try {
                val found = source.search(kind, title, year)
                if (found.isNotEmpty()) return found
            } catch (e: Exception) {
                failure = e
            }
        }
        failure?.let { throw it }
        return emptyList()
    }

    fun episode(ref: String, season: Int, episode: Int): EpisodeInfo? =
        sources.firstNotNullOfOrNull { it.episode(ref, season, episode) }
}

private fun String.idFor(service: String): Long? =
    if (startsWith("$service:")) substringAfter(':').toLongOrNull() else null
