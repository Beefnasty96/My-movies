package com.marquee.core

/** What a file name tells us about the video inside it. */
data class ParsedName(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
) {
    val isEpisode: Boolean get() = season != null && episode != null
}

object NameParser {
    private val extension = Regex("""\.(mp4|m4v|mkv|webm|avi|mov|ts|m2ts|mpg|mpeg|ogv|3gp|flv|wmv)$""", RegexOption.IGNORE_CASE)
    private val seasonEpisode = Regex("""(?<![a-z0-9])s(\d{1,2})[ ._-]*e(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE)
    private val crossEpisode = Regex("""(?<![a-z0-9])(\d{1,2})x(\d{2,3})(?!\d)""", RegexOption.IGNORE_CASE)
    private val wordyEpisode = Regex("""season[ ._-]*(\d{1,2}).*?episode[ ._-]*(\d{1,3})""", RegexOption.IGNORE_CASE)
    private val year = Regex("""(?<!\d)(?<!\dx)(19\d{2}|20\d{2})(?!\d|x\d)""")
    private val quality = Regex(
        """(?<![a-z0-9])(\d{3,4}[pi]|4k|uhd|hdr10?|bluray|blu-ray|brrip|bdrip|dvdrip|dvd|web-?dl|webrip|hdtv|x26[45]|h[ .]?26[45]|hevc|xvid|remux|remastered|512kb)(?![a-z0-9])""",
        RegexOption.IGNORE_CASE,
    )
    // Android's regex engine, unlike the desktop one, needs the closing brackets escaped.
    private val brackets = Regex("""\[[^\]]*\]|\{[^\}]*\}""")

    fun parse(fileName: String): ParsedName {
        val base = fileName.substringAfterLast('/').replace(extension, "").replace(brackets, " ")

        for (pattern in listOf(seasonEpisode, crossEpisode, wordyEpisode)) {
            val match = pattern.find(base) ?: continue
            val before = base.substring(0, match.range.first)
            // "Lucy.S01E02" has the show first; "S01E02 - Lucy" has it last.
            val source = before.ifBlankAfterClean { base.substring(match.range.last + 1) }
            val (title, showYear) = splitYear(source)
            return ParsedName(title, showYear, match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }

        val (title, movieYear) = splitYear(base)
        return ParsedName(title, movieYear)
    }

    private fun splitYear(text: String): Pair<String, Int?> {
        val cut = quality.find(text)?.takeIf { clean(text.substring(0, it.range.first)).isNotEmpty() }
        val head = if (cut != null) text.substring(0, cut.range.first) else text
        // The last year wins, so "2001 A Space Odyssey (1968)" and "1917.2019" both work.
        // A name that is only a year ("1984") is a title.
        val match = year.findAll(head).lastOrNull { clean(head.substring(0, it.range.first)).isNotEmpty() }
            ?: return clean(head) to null
        return clean(head.substring(0, match.range.first)) to match.value.toInt()
    }

    private fun clean(text: String): String = text
        .replace('_', ' ')
        .replace('.', ' ')
        .replace(Regex("""[()]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-', ',')

    private inline fun String.ifBlankAfterClean(other: () -> String): String =
        if (clean(this).isEmpty()) other() else this
}
