package com.marquee.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.marquee.app.data.Kind
import com.marquee.app.data.Library
import com.marquee.app.player.PlayerActivity

@Composable
fun LibraryScreen(library: Library, onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    if (library.titles.isEmpty()) {
        Message("Nothing here yet", "Add a link or videos from this device, or look in Find for free films.") {
            Button(onAdd) { Text("Add a video") }
        }
        return
    }
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf<Kind?>(null) }
    val shown = library.titles.filter { filter == null || it.kind == filter }
    val unfinished = library.continueWatching()
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    LazyVerticalGrid(
        GridCells.Adaptive(112.dp),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (unfinished.isNotEmpty() && filter == null) {
            item(span = full) { Text("Continue watching", Modifier.padding(6.dp), style = MaterialTheme.typography.titleLarge) }
            item(span = full) {
                LazyRow {
                    items(unfinished, { it.id }) { video ->
                        val title = library.title(video.titleId)
                        PosterCard(
                            video.still ?: title?.backdrop ?: title?.poster, title?.name ?: video.name,
                            listOfNotNull(video.episodeLabel, minutesLeft(video.duration - video.position)).joinToString(", "),
                            wide = true, progress = video.position.toFloat() / video.duration, modifier = Modifier.width(208.dp),
                        ) { context.startActivity(PlayerActivity.library(context, video.id)) }
                    }
                }
            }
        }
        item(span = full) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), Arrangement.spacedBy(8.dp)) {
                val choices = listOf(null to "All", Kind.MOVIE to "Movies", Kind.SHOW to "TV shows", Kind.CLIP to "YouTube")
                choices.forEach { (kind, label) -> FilterChip(filter == kind, { filter = kind }, { Text(label) }) }
            }
        }
        items(shown, { it.id }) { title ->
            val videos = library.videosOf(title.id)
            val detail = when (title.kind) {
                Kind.SHOW -> if (videos.size == 1) "1 episode" else "${videos.size} episodes"
                Kind.MOVIE -> title.year?.toString()
                Kind.CLIP -> title.overview
            }
            PosterCard(title.poster, title.name, detail) { onOpen(title.id) }
        }
        if (shown.isEmpty()) item(span = full) { Message("None yet", "Titles of this kind will show here.") }
    }
}

fun minutesLeft(ms: Long): String = (ms / 60_000).let { if (it >= 60) "${it / 60} h ${it % 60} min left" else "${maxOf(it, 1)} min left" }
