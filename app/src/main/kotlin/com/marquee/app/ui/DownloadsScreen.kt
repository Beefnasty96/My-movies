package com.marquee.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.marquee.app.app
import com.marquee.app.data.Library
import com.marquee.app.data.Source
import com.marquee.app.data.State
import com.marquee.app.data.Video
import com.marquee.app.download.Progress
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(library: Library, onOpen: (Long) -> Unit) {
    val app = LocalContext.current.app
    val progress by app.downloads.progress.collectAsState()
    val active = library.videos.filter { it.state != State.READY }
    val done = library.videos.filter { it.state == State.READY && it.source != Source.FILE }.sortedByDescending { it.added }
    if (active.isEmpty() && done.isEmpty()) {
        Message("No downloads", "Tap + to add a link, or look in Find.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp, 8.dp, 10.dp, 96.dp)) {
        items(active, { it.id }) { video ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Summary(video, library, Modifier.weight(1f), onOpen) { DownloadStatus(video, progress[video.id]) }
                when (video.state) {
                    State.PAUSED -> IconButton({ app.downloads.start(video.id) }) { Icon(Icons.Default.PlayArrow, "Resume") }
                    State.FAILED -> IconButton({ app.downloads.start(video.id) }) { Icon(Icons.Default.Refresh, "Try again") }
                    else -> IconButton({ app.downloads.pause(video.id) }) { Icon(Icons.Default.Pause, "Pause") }
                }
                IconButton({ app.scope.launch { app.repository.delete(video.id) } }) { Icon(Icons.Default.Close, "Cancel and remove") }
            }
        }
        if (done.isNotEmpty()) {
            item { Text("Finished, ${formatSize(done.sumOf { it.size })}", Modifier.padding(6.dp, 16.dp, 6.dp, 4.dp), style = MaterialTheme.typography.titleLarge) }
            items(done, { it.id }) { video ->
                Summary(video, library, Modifier.fillMaxWidth(), onOpen) {
                    Text(formatSize(video.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Summary(video: Video, library: Library, modifier: Modifier, onOpen: (Long) -> Unit, status: @Composable () -> Unit) {
    val title = library.title(video.titleId)
    Row(
        modifier.pressable(MaterialTheme.shapes.medium) { onOpen(video.titleId) }.padding(6.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Poster(title?.poster, "", Modifier.width(48.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(
                listOfNotNull(title?.name, video.episodeLabel).joinToString(", "),
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            status()
        }
    }
}

@Composable
fun DownloadStatus(video: Video, progress: Progress?) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val fraction = progress?.fraction
    val text = when (video.state) {
        State.QUEUED -> "Waiting to start"
        State.PAUSED -> "Paused"
        State.FAILED -> video.error ?: "Failed"
        State.READY -> ""
        State.RUNNING -> when {
            progress == null -> "Starting"
            // YouTube only reports how far along it is.
            video.source == Source.YOUTUBE -> "${((fraction ?: 0f) * 100).toInt()}%"
            else -> listOfNotNull(
                if (progress.total > 0) "${formatSize(progress.done)} of ${formatSize(progress.total)}" else formatSize(progress.done),
                progress.bytesPerSecond.takeIf { it > 0 }?.let { "${formatSize(it)}/s" },
            ).joinToString(", ")
        }
    }
    if (fraction != null && video.state == State.RUNNING) Bar(fraction)
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (video.state == State.FAILED) MaterialTheme.colorScheme.primary else quiet)
}
