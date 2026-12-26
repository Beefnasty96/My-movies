package com.marquee.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.marquee.app.app
import com.marquee.core.PlexPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(say: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 640.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Downloading(say)
        BoxArt(say)
        Plex(say)
        Text(
            "This product uses the TMDB API but is not endorsed or certified by TMDB. TV details also come from TVmaze, movie details from Wikipedia, " +
                "and free films from the Internet Archive. YouTube saving uses yt-dlp.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Section(name: String, about: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = MaterialTheme.typography.titleLarge)
        Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
private fun BoxArt(say: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    var key by rememberSaveable { mutableStateOf(app.settings.prefs.value.tmdbKey) }
    Section("Box art", "Works without an account. If you ever make a free TMDB account, its API key adds wide pictures and finds more titles.") {
        OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("TMDB API key (optional)") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                app.settings.update { it.copy(tmdbKey = key) }
                app.scope.launch {
                    // Titles added before the key was there get their art now.
                    app.store.library.value.titles.filter { it.ref == null }.forEach { runCatching { app.repository.identify(it.id) } }
                }
                say("Saved. Looking up missing box art.")
            }) { Text("Save") }
            TextButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.themoviedb.org/settings/api".toUri())) }
            }) { Text("Get a key") }
        }
    }
}

@Composable
private fun Plex(say: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val prefs by app.settings.prefs.collectAsState()
    var pin by remember { mutableStateOf<PlexPin?>(null) }

    suspend fun refresh(token: String) {
        val servers = withContext(Dispatchers.IO) { app.plex.servers(token) }
        app.settings.update { it.copy(plexToken = token, plexServers = servers) }
    }

    pin?.let { waiting ->
        LaunchedEffect(waiting) {
            // Plex's sign-in codes last for about half an hour. Ten minutes is plenty.
            repeat(300) {
                delay(2_000)
                val token = withContext(Dispatchers.IO) { runCatching { app.plex.checkPin(waiting) }.getOrNull() }
                if (token != null) {
                    runCatching { refresh(token) }.onFailure { say("Signed in, but couldn't load your servers") }
                        .onSuccess { say("Plex connected") }
                    pin = null
                    return@LaunchedEffect
                }
            }
            pin = null
        }
    }

    Section("Plex", "Optional. Browse, play and download from your own servers, and ones shared with you.") {
        when {
            prefs.plexToken != null -> {
                prefs.plexServers.forEach { Text(if (it.owned) it.name else "${it.name} (shared with you)") }
                if (prefs.plexServers.isEmpty()) Text("No servers on this account yet")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        scope.launch {
                            runCatching { refresh(prefs.plexToken!!) }
                                .onSuccess { say("Servers updated") }.onFailure { say("Couldn't reach Plex") }
                        }
                    }) { Text("Refresh servers") }
                    TextButton({ app.settings.update { it.copy(plexToken = null, plexServers = emptyList()) } }) { Text("Sign out") }
                }
            }
            pin != null -> {
                Text("Finish signing in on the Plex page, then come back here.")
                TextButton({ pin = null }) { Text("Cancel") }
            }
            else -> Button({
                scope.launch {
                    val created = withContext(Dispatchers.IO) { runCatching { app.plex.createPin() }.getOrNull() }
                    if (created == null) {
                        say("Couldn't reach Plex")
                    } else {
                        pin = created
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, app.plex.signInUrl(created).toUri())) }
                            .onFailure { say("No browser found to sign in with") }
                    }
                }
            }) { Text("Sign in to Plex") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Downloading(say: (String) -> Unit) {
    val app = LocalContext.current.app
    val prefs by app.settings.prefs.collectAsState()
    var updating by remember { mutableStateOf(false) }
    Section("Downloads", "Files are kept in the app's own folder, so uninstalling the app deletes them.") {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Only download on Wi-Fi")
            Switch(prefs.wifiOnly, { on -> app.settings.update { it.copy(wifiOnly = on) } })
        }
        Text("Best YouTube quality to save")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(480, 720, 1080, 2160).forEach { height ->
                FilterChip(prefs.youtubeHeight == height, { app.settings.update { it.copy(youtubeHeight = height) } }, { Text(if (height == 2160) "4K" else "${height}p") })
            }
        }
        OutlinedButton({
            updating = true
            app.scope.launch {
                val result = runCatching { app.youtube.update() }
                updating = false
                say(result.fold({ "YouTube support is up to date ($it)" }, { "Couldn't update. Check your connection." }))
            }
        }, enabled = !updating) { Text(if (updating) "Updating" else "Update YouTube support") }
    }
}
