# Marquee

An Android app that keeps a library of movies, TV and saved YouTube videos, looks up box art, downloads, and plays.
Made for the Samsung S24 Ultra and the AYN Thor (touch or gamepad). No account is needed.

- `core/`: file name parsing, and the Internet Archive, TVmaze, Wikipedia, TMDB and Plex clients. Plain Kotlin.
- `app/`: the Android app. Compose screens, WorkManager downloads, a Media3 player.

Build and test with JDK 17 or later and the Android SDK:

    ./gradlew :core:test :app:testDebugUnitTest
    ./gradlew :app:assembleRelease

Releases are signed with `signing/marquee.p12`, which is not in git. Without it the build uses the debug key, and the
result won't install over an existing copy.

Sources are limited to links the person supplies, free films marked public domain or Creative Commons, YouTube, and
Plex servers the person has access to. The app doesn't get around copy protection.

yt-dlp for Android (youtubedl-android) and the Media3 FFmpeg decoder are GPL-3.0, so a published copy of this app has
to be GPL-3.0 as well.
