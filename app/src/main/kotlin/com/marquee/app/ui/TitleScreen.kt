package com.marquee.app.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.marquee.app.app
import com.marquee.app.data.Kind
import com.marquee.app.data.Library
import com.marquee.app.data.Source
import com.marquee.app.data.State
import com.marquee.app.data.Title
import com.marquee.app.data.Video
import com.marquee.app.player.PlayerActivity
import com.marquee.core.HttpStatusException
import com.marquee.core.TitleMatch
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitleScreen(title: Title, library: Library, say: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val videos = library.videosOf(title.id)
    var matching by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Video?>(null) }
    val play: (Video) -> Unit = { context.startActivity(PlayerActivity.library(context, it.id)) }
    BackHandler(onBack = onBack)

    // Carry on with what was started, otherwise the first one not watched yet.
    val ready = videos.filter { it.state == State.READY }
    val next = ready.filter { it.started }.maxByOrNull { it.lastPlayed } ?: ready.firstOrNull { !it.watched } ?: ready.firstOrNull()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Box {
                if (title.backdrop != null) {
                    AsyncImage(title.backdrop, null, Modifier.fillMaxWidth().height(220.dp), contentScale = ContentScale.Crop)
                    Box(
                        Modifier.fillMaxWidth().height(221.dp)
                            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), MaterialTheme.colorScheme.background))),
                    )
                }
                Column {
                    IconButton(onBack, Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Row(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = if (title.backdrop != null) 56.dp else 0.dp),
                        Arrangement.spacedBy(16.dp),
                        Alignment.Bottom,
                    ) {
                        if (title.kind != Kind.CLIP) Poster(title.poster, title.name, Modifier.width(116.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title.name, style = MaterialTheme.typography.headlineMedium)
                            val facts = when (title.kind) {
                                Kind.CLIP -> title.overview
                                Kind.SHOW -> listOfNotNull(title.year, "TV show").joinToString(", ")
                                Kind.MOVIE -> title.year?.toString().orEmpty()
                            }
                            if (facts.isNotEmpty()) Text(facts, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item {
            FlowRow(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                if (next != null) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    Button({ play(next) }, Modifier.focusRequester(focus)) {
                        Icon(Icons.Default.PlayArrow, null)
                        Text(listOfNotNull(if (next.started) "Resume" else "Play", next.episodeLabel).joinToString(" "), Modifier.padding(start = 6.dp))
                    }
                }
                if (title.kind != Kind.CLIP) {
                    OutlinedButton({ matching = true }) { Text("Fix match") }
                    OutlinedButton({
                        val search = "https://www.justwatch.com/us/search".toUri().buildUpon().appendQueryParameter("q", title.name).build()
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, search)) }
                    }) { Text("Where to stream") }
                }
            }
        }
        if (title.kind != Kind.CLIP && title.overview.isNotBlank()) {
            item { Text(title.overview, Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), style = MaterialTheme.typography.bodyLarge) }
        }
        videos.groupBy { it.season }.forEach { (season, group) ->
            if (season != null) {
                item(key = "season-$season") {
                    Text(if (season == 0) "Specials" else "Season $season", Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleLarge)
                }
            }
            items(group, { it.id }) { video -> VideoRow(video, title, onPlay = { play(video) }, onDelete = { deleting = video }) }
        }
    }

    if (matching) MatchDialog(title, say) { matching = false }
    deleting?.let { video ->
        val onDevice = video.source == Source.FILE
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(if (onDevice) "Remove from library?" else "Delete this download?") },
            text = { Text(if (onDevice) "The video file stays on your device." else "This deletes the file from this device.") },
            confirmButton = {
                Button({
                    app.scope.launch { app.repository.delete(video.id) }
                    deleting = null
                }) { Text(if (onDevice) "Remove" else "Delete") }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun VideoRow(video: Video, title: Title, onPlay: () -> Unit, onDelete: () -> Unit) {
    val app = LocalContext.current.app
    val progress by app.downloads.progress.collectAsState()
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).pressable(MaterialTheme.shapes.medium) {
                when (video.state) {
                    State.READY -> onPlay()
                    State.FAILED, State.PAUSED -> app.downloads.start(video.id)
                    else -> app.downloads.pause(video.id)
                }
            }.padding(6.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            if (video.episode != null) Poster(video.still ?: title.backdrop, "${video.episode}", Modifier.width(120.dp), wide = true)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                val name = if (video.episode != null) "${video.episode}. ${video.name}" else video.name
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (video.state == State.READY) {
                    if (video.overview.isNotBlank()) {
                        Text(video.overview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else if (video.size > 0) {
                        Text(formatSize(video.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (video.started) Bar(video.position.toFloat() / video.duration)
                } else {
                    DownloadStatus(video, progress[video.id])
                }
            }
            if (video.watched) Icon(Icons.Default.CheckCircle, "Watched", tint = MaterialTheme.colorScheme.secondary)
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More for ${video.name}") }
            DropdownMenu(menu, { menu = false }) {
                if (video.state == State.READY) {
                    DropdownMenuItem({ Text(if (video.watched) "Mark as not watched" else "Mark as watched") }, {
                        app.repository.setWatched(video.id, !video.watched)
                        menu = false
                    })
                }
                DropdownMenuItem({ Text(if (video.source == Source.FILE) "Remove from library" else "Delete download") }, {
                    menu = false
                    onDelete()
                })
            }
        }
    }
}

@Composable
private fun MatchDialog(title: Title, say: (String) -> Unit, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(title.name) }
    var found by remember { mutableStateOf<List<TitleMatch>>(emptyList()) }
    var status by remember { mutableStateOf("Searching") }

    fun search() {
        status = "Searching"
        scope.launch {
            val result = runCatching { app.repository.search(title.kind, query, null) }
            found = result.getOrDefault(emptyList())
            val error = result.exceptionOrNull()
            status = when {
                error is HttpStatusException && error.code == 401 -> "TMDB didn't accept your key. Check it in Settings."
                error != null -> "Couldn't search. Check your connection."
                found.isEmpty() -> "Nothing found. Try a different name."
                else -> ""
            }
        }
    }
    LaunchedEffect(Unit) { search() }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Fix match") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true)
                if (status.isNotEmpty()) Text(status)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(found, { it.ref }) { match ->
                        Row(
                            Modifier.fillMaxWidth().pressable(MaterialTheme.shapes.medium) {
                                app.scope.launch { app.repository.apply(title.id, match) }
                                say("Updating details")
                                onClose()
                            }.padding(6.dp),
                            Arrangement.spacedBy(12.dp),
                            Alignment.CenterVertically,
                        ) {
                            Poster(match.posterUrl, "", Modifier.width(48.dp))
                            Column {
                                Text(match.title, style = MaterialTheme.typography.titleSmall)
                                Text(match.year?.toString().orEmpty(), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button({ search() }) { Text("Search") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
