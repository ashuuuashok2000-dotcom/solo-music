package com.solo.music

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class SavedPlaylist(
    val id: Long,
    val name: String,
    val trackCount: Int
)

class PlaylistStore(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    "solo_playlists.db",
    null,
    3
) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE playlists (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                created_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE playlist_tracks (
                playlist_id INTEGER NOT NULL,
                position INTEGER NOT NULL,
                track_id TEXT NOT NULL,
                title TEXT NOT NULL,
                creator TEXT NOT NULL,
                audio_url TEXT NOT NULL,
                source TEXT NOT NULL,
                license TEXT NOT NULL,
                license_url TEXT NOT NULL,
                landing_url TEXT NOT NULL,
                album TEXT NOT NULL DEFAULT '',
                language TEXT NOT NULL DEFAULT '',
                search_aliases TEXT NOT NULL DEFAULT '',
                tags TEXT NOT NULL DEFAULT '',
                PRIMARY KEY (playlist_id, track_id),
                FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_playlist_tracks_order ON playlist_tracks(playlist_id, position)")
        db.execSQL(
            """CREATE TABLE liked_tracks (
                position INTEGER PRIMARY KEY,
                track_id TEXT NOT NULL UNIQUE,
                title TEXT NOT NULL,
                creator TEXT NOT NULL,
                audio_url TEXT NOT NULL,
                source TEXT NOT NULL,
                license TEXT NOT NULL,
                license_url TEXT NOT NULL,
                landing_url TEXT NOT NULL,
                album TEXT NOT NULL DEFAULT '',
                language TEXT NOT NULL DEFAULT '',
                search_aliases TEXT NOT NULL DEFAULT '',
                tags TEXT NOT NULL DEFAULT ''
            )""".trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE playlist_tracks ADD COLUMN album TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE playlist_tracks ADD COLUMN language TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE playlist_tracks ADD COLUMN search_aliases TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE playlist_tracks ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) {
            db.execSQL(
                """CREATE TABLE liked_tracks (
                    position INTEGER PRIMARY KEY,
                    track_id TEXT NOT NULL UNIQUE,
                    title TEXT NOT NULL,
                    creator TEXT NOT NULL,
                    audio_url TEXT NOT NULL,
                    source TEXT NOT NULL,
                    license TEXT NOT NULL,
                    license_url TEXT NOT NULL,
                    landing_url TEXT NOT NULL,
                    album TEXT NOT NULL DEFAULT '',
                    language TEXT NOT NULL DEFAULT '',
                    search_aliases TEXT NOT NULL DEFAULT '',
                    tags TEXT NOT NULL DEFAULT ''
                )""".trimIndent()
            )
        }
    }

    fun createPlaylist(name: String): Long {
        val cleanName = name.trim().take(80)
        require(cleanName.isNotBlank()) { "Playlist name cannot be empty." }
        val values = android.content.ContentValues().apply {
            put("name", cleanName)
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insertOrThrow("playlists", null, values)
    }

    fun renamePlaylist(id: Long, name: String) {
        val cleanName = name.trim().take(80)
        require(cleanName.isNotBlank()) { "Playlist name cannot be empty." }
        val values = android.content.ContentValues().apply { put("name", cleanName) }
        check(writableDatabase.update("playlists", values, "id=?", arrayOf(id.toString())) == 1) {
            "Playlist no longer exists."
        }
    }

    fun deletePlaylist(id: Long) {
        writableDatabase.delete("playlists", "id=?", arrayOf(id.toString()))
    }

    fun listPlaylists(): List<SavedPlaylist> {
        val result = mutableListOf<SavedPlaylist>()
        val sql = """SELECT p.id, p.name, COUNT(t.track_id)
            FROM playlists p LEFT JOIN playlist_tracks t ON t.playlist_id=p.id
            GROUP BY p.id ORDER BY p.name COLLATE NOCASE"""
        readableDatabase.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                result += SavedPlaylist(cursor.getLong(0), cursor.getString(1), cursor.getInt(2))
            }
        }
        return result
    }

    fun addTrack(playlistId: Long, track: MusicTrack) {
        require(track.audioUrl.startsWith("https://")) { "Only secure HTTPS audio URLs can be saved." }
        val db = writableDatabase
        val values = android.content.ContentValues().apply {
            put("playlist_id", playlistId)
            put("position", nextPosition(db, playlistId))
            put("track_id", track.id)
            put("title", track.title)
            put("creator", track.creator)
            put("audio_url", track.audioUrl)
            put("source", track.source)
            put("license", track.license)
            put("license_url", track.licenseUrl)
            put("landing_url", track.landingUrl)
            put("album", track.album)
            put("language", track.language)
            put("search_aliases", track.searchAliases)
            put("tags", track.tags)
        }
        val inserted = db.insertWithOnConflict(
            "playlist_tracks",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        )
        if (inserted == -1L) throw IllegalStateException("This song is already in the playlist.")
    }

    private fun nextPosition(db: SQLiteDatabase, playlistId: Long): Int {
        db.rawQuery(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlist_id=?",
            arrayOf(playlistId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun getTracks(playlistId: Long): List<MusicTrack> {
        val tracks = mutableListOf<MusicTrack>()
        readableDatabase.query(
            "playlist_tracks",
            arrayOf("track_id", "title", "creator", "audio_url", "source", "license", "license_url", "landing_url", "album", "language", "search_aliases", "tags"),
            "playlist_id=?",
            arrayOf(playlistId.toString()),
            null,
            null,
            "position ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tracks += MusicTrack(
                    id = cursor.getString(0),
                    title = cursor.getString(1),
                    creator = cursor.getString(2),
                    audioUrl = cursor.getString(3),
                    source = cursor.getString(4),
                    license = cursor.getString(5),
                    licenseUrl = cursor.getString(6),
                    landingUrl = cursor.getString(7),
                    album = cursor.getString(8),
                    language = cursor.getString(9),
                    searchAliases = cursor.getString(10),
                    tags = cursor.getString(11)
                )
            }
        }
        return tracks
    }

    fun removeTrack(playlistId: Long, trackId: String) {
        writableDatabase.delete(
            "playlist_tracks",
            "playlist_id=? AND track_id=?",
            arrayOf(playlistId.toString(), trackId)
        )
        val tracks = getTracks(playlistId)
        val db = writableDatabase
        db.beginTransaction()
        try {
            tracks.forEachIndexed { index, track ->
                val values = android.content.ContentValues().apply { put("position", index) }
                db.update(
                    "playlist_tracks",
                    values,
                    "playlist_id=? AND track_id=?",
                    arrayOf(playlistId.toString(), track.id)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listLikedTracks(): List<MusicTrack> {
        val tracks = mutableListOf<MusicTrack>()
        readableDatabase.query(
            "liked_tracks",
            arrayOf("track_id", "title", "creator", "audio_url", "source", "license", "license_url", "landing_url", "album", "language", "search_aliases", "tags"),
            null, null, null, null, "position ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tracks += MusicTrack(
                    id = cursor.getString(0), title = cursor.getString(1),
                    creator = cursor.getString(2), audioUrl = cursor.getString(3),
                    source = cursor.getString(4), license = cursor.getString(5),
                    licenseUrl = cursor.getString(6), landingUrl = cursor.getString(7),
                    album = cursor.getString(8), language = cursor.getString(9),
                    searchAliases = cursor.getString(10), tags = cursor.getString(11)
                )
            }
        }
        return tracks
    }

    fun isLiked(trackId: String): Boolean =
        readableDatabase.query(
            "liked_tracks", arrayOf("track_id"), "track_id=?",
            arrayOf(trackId), null, null, null
        ).use { it.moveToFirst() }

    fun addLikedTrack(track: MusicTrack) {
        require(track.audioUrl.startsWith("https://")) { "Only secure HTTPS audio URLs can be saved." }
        val db = writableDatabase
        val values = android.content.ContentValues().apply {
            put("position", listLikedTracks().size)
            put("track_id", track.id)
            put("title", track.title)
            put("creator", track.creator)
            put("audio_url", track.audioUrl)
            put("source", track.source)
            put("license", track.license)
            put("license_url", track.licenseUrl)
            put("landing_url", track.landingUrl)
            put("album", track.album)
            put("language", track.language)
            put("search_aliases", track.searchAliases)
            put("tags", track.tags)
        }
        db.insertWithOnConflict("liked_tracks", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeLikedTrack(trackId: String) {
        writableDatabase.delete("liked_tracks", "track_id=?", arrayOf(trackId))
        val remaining = listLikedTracks()
        val db = writableDatabase
        db.beginTransaction()
        try {
            remaining.forEachIndexed { index, track ->
                val values = android.content.ContentValues().apply { put("position", index) }
                db.update("liked_tracks", values, "track_id=?", arrayOf(track.id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun toggleLikedTrack(track: MusicTrack): Boolean {
        return if (isLiked(track.id)) {
            removeLikedTrack(track.id)
            false
        } else {
            addLikedTrack(track)
            true
        }
    }

    fun exportPlaylist(playlistId: Long): String {
        val playlist = listPlaylists().firstOrNull { it.id == playlistId }
            ?: error("Playlist no longer exists.")
        val root = JSONObject().put("format", "solo-music-playlist").put("version", 1)
        val item = JSONObject().put("name", playlist.name)
        val tracks = JSONArray()
        getTracks(playlistId).forEach { track ->
            tracks.put(
                JSONObject()
                    .put("id", track.id)
                    .put("title", track.title)
                    .put("creator", track.creator)
                    .put("audioUrl", track.audioUrl)
                    .put("source", track.source)
                    .put("license", track.license)
                    .put("licenseUrl", track.licenseUrl)
                    .put("landingUrl", track.landingUrl)
                    .put("album", track.album)
                    .put("language", track.language)
                    .put("searchAliases", track.searchAliases)
                    .put("tags", track.tags)
            )
        }
        item.put("tracks", tracks)
        root.put("playlists", JSONArray().put(item))
        return root.toString(2)
    }

    fun importPlaylists(jsonText: String): Int {
        val root = JSONObject(jsonText)
        require(root.optString("format") == "solo-music-playlist") { "This is not a Solo Music playlist backup." }
        require(root.optInt("version") == 1) { "Unsupported playlist backup version." }
        val playlists = root.optJSONArray("playlists") ?: error("Backup contains no playlists.")
        var imported = 0
        for (i in 0 until playlists.length()) {
            val item = playlists.optJSONObject(i) ?: continue
            val name = item.optString("name").trim().take(80)
            if (name.isBlank()) continue
            val playlistId = try {
                createPlaylist(name)
            } catch (_: Exception) {
                createPlaylist("${name.take(65)} (Imported ${System.currentTimeMillis() % 100000})")
            }
            val tracks = item.optJSONArray("tracks") ?: JSONArray()
            for (j in 0 until tracks.length()) {
                val saved = tracks.optJSONObject(j) ?: continue
                val audioUrl = saved.optString("audioUrl")
                val license = saved.optString("license")
                if (!audioUrl.startsWith("https://") || license.isBlank()) continue
                val track = MusicTrack(
                    id = saved.optString("id").ifBlank { "import:${playlistId}:$j" },
                    title = saved.optString("title").ifBlank { "Untitled audio" },
                    creator = saved.optString("creator").ifBlank { "Unknown creator" },
                    audioUrl = audioUrl,
                    source = saved.optString("source").ifBlank { "Imported playlist" },
                    license = license,
                    licenseUrl = saved.optString("licenseUrl"),
                    landingUrl = saved.optString("landingUrl"),
                    album = saved.optString("album"),
                    language = saved.optString("language"),
                    searchAliases = saved.optString("searchAliases"),
                    tags = saved.optString("tags")
                )
                runCatching { addTrack(playlistId, track) }
            }
            imported++
        }
        return imported
    }
}
