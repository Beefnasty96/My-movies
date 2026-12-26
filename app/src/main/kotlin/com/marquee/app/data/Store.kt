package com.marquee.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The library on disk. [library] always holds the current contents. */
class Store(context: Context, name: String? = "library.db") : SQLiteOpenHelper(context, name, null, 1) {
    private val current = MutableStateFlow(Library())
    val library: StateFlow<Library> = current

    init {
        current.value = read()
    }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE titles(id INTEGER PRIMARY KEY, kind TEXT NOT NULL, name TEXT NOT NULL, year INTEGER,
               overview TEXT NOT NULL, poster TEXT, backdrop TEXT, ref TEXT)""",
        )
        db.execSQL(
            """CREATE TABLE videos(id INTEGER PRIMARY KEY AUTOINCREMENT,
               title_id INTEGER NOT NULL REFERENCES titles(id) ON DELETE CASCADE,
               season INTEGER, episode INTEGER, name TEXT NOT NULL, overview TEXT NOT NULL, still TEXT,
               source TEXT NOT NULL, url TEXT NOT NULL, server TEXT, path TEXT, state TEXT NOT NULL, error TEXT,
               size INTEGER NOT NULL, position INTEGER NOT NULL, duration INTEGER NOT NULL,
               last_played INTEGER NOT NULL, added INTEGER NOT NULL)""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized fun add(title: Title): Long = writableDatabase.insertOrThrow("titles", null, title.values()).also { refresh() }

    @Synchronized fun add(video: Video): Long = writableDatabase.insertOrThrow("videos", null, video.values()).also { refresh() }

    @Synchronized fun updateTitle(id: Long, change: (Title) -> Title) {
        val old = current.value.title(id) ?: return
        writableDatabase.update("titles", change(old).values(), "id=?", arrayOf("$id"))
        refresh()
    }

    /** Returns false when the video is gone. */
    @Synchronized fun updateVideo(id: Long, change: (Video) -> Video): Boolean {
        val old = current.value.video(id) ?: return false
        writableDatabase.update("videos", change(old).values(), "id=?", arrayOf("$id"))
        refresh()
        return true
    }

    /** Removes the video, and its title when that was the last one. */
    @Synchronized fun deleteVideo(id: Long) {
        writableDatabase.delete("videos", "id=?", arrayOf("$id"))
        writableDatabase.delete("titles", "id NOT IN (SELECT title_id FROM videos)", null)
        refresh()
    }

    private fun refresh() {
        current.value = read()
    }

    private fun read(): Library = Library(
        titles = readableDatabase.query("titles", null, null, null, null, null, "name COLLATE NOCASE").mapRows {
            Title(
                id = long("id"), kind = Kind.valueOf(text("kind")!!), name = text("name")!!, year = int("year"),
                overview = text("overview")!!, poster = text("poster"), backdrop = text("backdrop"), ref = text("ref"),
            )
        },
        videos = readableDatabase.query("videos", null, null, null, null, null, "id").mapRows {
            Video(
                id = long("id"), titleId = long("title_id"), season = int("season"), episode = int("episode"),
                name = text("name")!!, overview = text("overview")!!, still = text("still"),
                source = Source.valueOf(text("source")!!), url = text("url")!!, server = text("server"), path = text("path"),
                state = State.valueOf(text("state")!!), error = text("error"), size = long("size"),
                position = long("position"), duration = long("duration"), lastPlayed = long("last_played"), added = long("added"),
            )
        },
    )

    private fun <T> Cursor.mapRows(row: Cursor.() -> T): List<T> = use { buildList { while (it.moveToNext()) add(it.row()) } }
    private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.int(column: String) = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getInt(it) }
    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))

    private fun Title.values() = ContentValues().apply {
        put("kind", kind.name); put("name", name); put("year", year); put("overview", overview)
        put("poster", poster); put("backdrop", backdrop); put("ref", ref)
    }

    private fun Video.values() = ContentValues().apply {
        put("title_id", titleId); put("season", season); put("episode", episode); put("name", name)
        put("overview", overview); put("still", still); put("source", source.name); put("url", url)
        put("server", server); put("path", path); put("state", state.name); put("error", error); put("size", size)
        put("position", position); put("duration", duration); put("last_played", lastPlayed); put("added", added)
    }
}
