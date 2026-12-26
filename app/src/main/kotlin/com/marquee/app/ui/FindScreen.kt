package com.marquee.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marquee.app.app
import com.marquee.app.player.PlayerActivity
import com.marquee.core.ArchiveFile
import com.marquee.core.ArchiveItem
import com.marquee.core.PlexItem
import com.marquee.core.PlexSection
import com.marquee.core.PlexServer
import com.marquee.core.PlexVideos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl

private sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Failed(val message: String) : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
}

private suspend fun <T> load(set: (Load<T>) -> Unit, work: () -> T) {
    set(Load.Busy)
    set(
        try {
            Load.Done(withContext(Dispatchers.IO) { work() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e.message ?: "No connection")
        },
    )
}

@Composable
fun FindScreen(say: (String) -> Unit, onSettings: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(page) {
            Tab(page == 0, { page = 0 }, text = { Text("Free films") })
            Tab(page == 1, { page = 1 }, text = { Text("Plex") })
        }
        if (page == 0) ArchivePage(say) else PlexPage(say, onSettings)
    }
}

@Composable
private fun ArchivePage(say: (String) -> Unit) {
    val app = LocalContext.current.app
    var typed by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var pages by remember(query) { mutableIntStateOf(1) }
    var items by remember(query) { mutableStateOf<List<ArchiveItem>>(emptyList()) }
    var state by remember { mutableStateOf<Load<List<ArchiveItem>>>(Load.Busy) }
    var picked by remember { mutableStateOf<ArchiveItem?>(null) }

    LaunchedEffect(query, pages) {
        load({ state = it }) { app.archive.search(query, pages) }
        (state as? Load.Done)?.let { done -> items = (items + done.value).distinctBy { it.id } }
    }

    Column {
        OutlinedTextField(
            typed, { typed = it }, Modifier.fillMaxWidth().padding(16.dp, 12.dp),
            label = { Text("Search the Internet Archive") },
            supportingText = { Text("Films and shows marked public domain or Creative Commons") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { query = typed.trim() }),
        )
        LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp, 0.dp, 10.dp, 32.dp)) {
            items(items, { it.id }) { item -> PosterCard(item.posterUrl, item.title, item.year?.toString()) { picked = item } }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                when (val now = state) {
                    Load.Busy -> Message("Searching", "")
                    is Load.Failed -> Message("Couldn't search", now.message)
                    is Load.Done -> if (items.isEmpty()) {
                        Message("Nothing found", "Try fewer words.")
                    } else if (now.value.isNotEmpty()) {
                        TextButton({ pages++ }) { Text("Show more") }
                    }
                }
            }
        }
    }

    picked?.let { item ->
        var files by remember { mutableStateOf<Load<List<ArchiveFile>>>(Load.Busy) }
        LaunchedEffect(item) { load({ files = it }) { app.archive.files(item.id) } }
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(item.title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (item.description.isNotBlank()) {
                        item { Text(item.description, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp)) }
                    }
                    when (val now = files) {
                        Load.Busy -> item { Text("Loading files") }
                        is Load.Failed -> item { Text("Couldn't load the files. ${now.message}") }
                        is Load.Done -> {
                            if (now.value.isEmpty()) item { Text("This one has no file your device can play.") }
                            items(now.value, { it.name }) { file ->
                                FileRow(file.name, listOfNotNull(file.height?.let { "${it}p" }, formatSize(file.sizeBytes)).joinToString(", ")) {
                                    app.repository.addArchive(item, file)
                                    say("Downloading ${item.title}")
                                    picked = null
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ picked = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun FileRow(name: String, detail: String, onDownload: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onDownload) { Text("Download") }
    }
}

private data class Open(val server: PlexServer, val base: HttpUrl, val sections: List<PlexSection>)

@Composable
private fun PlexPage(say: (String) -> Unit, onSettings: () -> Unit) {
    val app = LocalContext.current.app
    val prefs by app.settings.prefs.collectAsState()
    if (prefs.plexToken == null) {
        Message("Connect Plex", "Sign in to browse your own servers and the ones friends share with you.") {
            Button(onSettings) { Text("Go to Settings") }
        }
        return
    }
    if (prefs.plexServers.isEmpty()) {
        Message("No servers", "This Plex account has no servers, and nobody has shared one with it.")
        return
    }

    var serverId by rememberSaveable { mutableStateOf(prefs.plexServers.first().id) }
    val server = prefs.plexServers.find { it.id == serverId } ?: prefs.plexServers.first()
    var open by remember { mutableStateOf<Load<Open>>(Load.Busy) }
    var section by remember(server.id) { mutableStateOf<PlexSection?>(null) }
    var items by remember(section) { mutableStateOf<List<PlexItem>>(emptyList()) }
    var start by remember(section) { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<Load<List<PlexItem>>>(Load.Busy) }
    var picked by remember { mutableStateOf<PlexItem?>(null) }

    LaunchedEffect(server.id) {
        load({ open = it }) {
            val base = app.plex.connect(server)
            Open(server, base, app.plex.sections(base, server))
        }
        section = (open as? Load.Done)?.value?.sections?.firstOrNull()
    }
    val ready = (open as? Load.Done)?.value?.takeIf { it.server.id == server.id }
    LaunchedEffect(ready, section, start) {
        val from = ready ?: return@LaunchedEffect
        val current = section ?: return@LaunchedEffect
        load({ state = it }) { app.plex.items(from.base, from.server, current, start) }
        (state as? Load.Done)?.let { done -> items = (items + done.value).distinctBy { it.key } }
    }

    Column {
        LazyRow(contentPadding = PaddingValues(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (prefs.plexServers.size > 1) {
                items(prefs.plexServers, { it.id }) { FilterChip(it.id == server.id, { serverId = it.id }, { Text(it.name) }) }
            }
            items(ready?.sections.orEmpty(), { "section-${it.key}" }) { FilterChip(it == section, { section = it }, { Text(it.title) }) }
        }
        when (val now = open) {
            Load.Busy -> Message("Connecting to ${server.name}", "")
            is Load.Failed -> Message("Couldn't connect", now.message)
            is Load.Done -> LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp, 0.dp, 10.dp, 32.dp)) {
                items(items, { it.key }) { item ->
                    val art = item.posterPath?.let { app.plex.imageUrl(now.value.base, it, 300, 450).toString() }
                    PosterCard(art, item.title, item.year?.toString(), plexToken = server.token) { picked = item }
                }
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    when (val page = state) {
                        Load.Busy -> Message("Loading", "")
                        is Load.Failed -> Message("Couldn't load", page.message)
                        is Load.Done -> if (page.value.size == 100) TextButton({ start += 100 }) { Text("Show more") }
                    }
                }
            }
        }
    }
    val item = picked
    if (item != null && ready != null) PlexDialog(ready, item, say) { picked = null }
}

@Composable
private fun PlexDialog(open: Open, item: PlexItem, say: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    var videos by remember { mutableStateOf<Load<PlexVideos>>(Load.Busy) }
    LaunchedEffect(item) { load({ videos = it }) { app.plex.videos(open.base, open.server, item) } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.overview.isNotBlank()) {
                    item { Text(item.overview, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp)) }
                }
                when (val now = videos) {
                    Load.Busy -> item { Text("Loading") }
                    is Load.Failed -> item { Text("Couldn't load this. ${now.message}") }
                    is Load.Done -> {
                        if (!now.value.mayDownload) item { Text("${open.server.name}'s owner hasn't turned on downloads for you, so you can only stream this.") }
                        items(now.value.videos, { it.partKey }) { video ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    val label = if (video.season != null && video.episode != null) "S${video.season} E${video.episode}  " else ""
                                    Text(label + video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(formatSize(video.sizeBytes), style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton({ context.startActivity(PlayerActivity.plex(context, open.server.id, video.partKey, video.title)) }) { Text("Play") }
                                if (now.value.mayDownload) {
                                    TextButton({
                                        app.repository.addPlex(open.server, open.base, item, video)
                                        say("Downloading ${video.title}")
                                    }) { Text("Download") }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close") } },
    )
}
