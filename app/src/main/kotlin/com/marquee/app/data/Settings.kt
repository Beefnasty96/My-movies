package com.marquee.app.data

import android.content.Context
import androidx.core.content.edit
import com.marquee.core.PlexServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

data class Prefs(
    val tmdbKey: String,
    val wifiOnly: Boolean,
    val youtubeHeight: Int,
    val plexToken: String?,
    val plexServers: List<PlexServer>,
)

/** Kept in the app's private storage, which other apps can't read and which is left out of backups. */
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val servers = ListSerializer(PlexServer.serializer())
    private val current = MutableStateFlow(read())
    val prefs: StateFlow<Prefs> = current

    /** Names this install to Plex. */
    val clientId: String = store.getString("client_id", null)
        ?: UUID.randomUUID().toString().also { id -> store.edit { putString("client_id", id) } }

    fun update(change: (Prefs) -> Prefs) {
        val next = change(current.value)
        store.edit {
            putString("tmdb_key", next.tmdbKey)
            putBoolean("wifi_only", next.wifiOnly)
            putInt("youtube_height", next.youtubeHeight)
            putString("plex_token", next.plexToken)
            putString("plex_servers", Json.encodeToString(servers, next.plexServers))
        }
        current.value = next
    }

    private fun read() = Prefs(
        tmdbKey = store.getString("tmdb_key", "").orEmpty(),
        wifiOnly = store.getBoolean("wifi_only", false),
        youtubeHeight = store.getInt("youtube_height", 1080),
        plexToken = store.getString("plex_token", null),
        plexServers = store.getString("plex_servers", null)
            ?.let { runCatching { Json.decodeFromString(servers, it) }.getOrNull() }.orEmpty(),
    )
}
