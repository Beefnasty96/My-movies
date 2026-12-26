package com.marquee.core

import kotlin.test.Test
import kotlin.test.assertEquals

class NameParserTest {
    private fun check(name: String, title: String, year: Int? = null, season: Int? = null, episode: Int? = null) =
        assertEquals(ParsedName(title, year, season, episode), NameParser.parse(name), name)

    @Test fun movies() {
        check("Night.of.the.Living.Dead.1968.1080p.BluRay.x264.mkv", "Night of the Living Dead", 1968)
        check("His Girl Friday (1940).mp4", "His Girl Friday", 1940)
        check("2001 A Space Odyssey (1968).mkv", "2001 A Space Odyssey", 1968)
        check("1917.2019.720p.mp4", "1917", 2019)
        check("1984.mp4", "1984")
        check("holiday_video.mp4", "holiday video")
        check("charade_512kb.mp4", "charade")
    }

    @Test fun episodes() {
        check("The.Lucy.Show.S01E02.720p.mkv", "The Lucy Show", null, 1, 2)
        check("Battlestar Galactica (2003) - s02e10 - Pegasus.mkv", "Battlestar Galactica", 2003, 2, 10)
        check("Dragnet 3x07.mp4", "Dragnet", null, 3, 7)
        check("Dragnet Season 2 Episode 11.mp4", "Dragnet", null, 2, 11)
        check("S01E05 - One Step Beyond.mp4", "One Step Beyond", null, 1, 5)
    }

    @Test fun resolutionIsNotAnEpisode() = check("Home Movie 1920x1080.mp4", "Home Movie 1920x1080")
}
