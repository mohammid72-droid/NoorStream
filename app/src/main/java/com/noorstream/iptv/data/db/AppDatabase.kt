package com.noorstream.iptv.data.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.noorstream.iptv.data.model.Category
import com.noorstream.iptv.data.model.Playlist
import com.noorstream.iptv.data.model.PlaylistType
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType

/**
 * Lightweight SQLite database without ORM/KSP overhead.
 * Uses compiled SQLiteStatement inside transactions so 20,000+ channels sync in under a second.
 * Favorites and recent playback positions live in separate tables so re-syncs never lose them.
 */
class AppDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE playlists (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                type TEXT NOT NULL,
                server_url TEXT NOT NULL,
                username TEXT DEFAULT '',
                password TEXT DEFAULT '',
                user_agent TEXT DEFAULT '',
                exp_date TEXT DEFAULT '',
                status TEXT DEFAULT '',
                max_connections TEXT DEFAULT '',
                last_synced INTEGER DEFAULT 0,
                live_count INTEGER DEFAULT 0,
                movie_count INTEGER DEFAULT 0,
                series_count INTEGER DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE streams (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                playlist_id INTEGER NOT NULL,
                stream_id TEXT NOT NULL,
                type TEXT NOT NULL,
                name TEXT NOT NULL,
                category_id TEXT NOT NULL,
                category_name TEXT NOT NULL,
                icon_url TEXT DEFAULT '',
                stream_url TEXT DEFAULT '',
                container_ext TEXT DEFAULT '',
                tvg_id TEXT DEFAULT '',
                user_agent TEXT DEFAULT '',
                referrer TEXT DEFAULT '',
                rating TEXT DEFAULT '',
                plot TEXT DEFAULT '',
                release_date TEXT DEFAULT '',
                genre TEXT DEFAULT '',
                FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_streams_pl_type_cat ON streams(playlist_id, type, category_id)")
        db.execSQL("CREATE INDEX idx_streams_pl_type_name ON streams(playlist_id, type, name)")

        db.execSQL(
            """
            CREATE TABLE favorites (
                playlist_id INTEGER NOT NULL,
                stream_id TEXT NOT NULL,
                type TEXT NOT NULL,
                PRIMARY KEY (playlist_id, stream_id, type),
                FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE recent (
                playlist_id INTEGER NOT NULL,
                stream_id TEXT NOT NULL,
                type TEXT NOT NULL,
                position_ms INTEGER DEFAULT 0,
                played_at INTEGER NOT NULL,
                PRIMARY KEY (playlist_id, stream_id, type),
                FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here
    }

    // ---- Playlists ----

    fun insertPlaylist(playlist: Playlist): Long {
        val values = playlist.toContentValues()
        return writableDatabase.insert("playlists", null, values)
    }

    fun updatePlaylist(playlist: Playlist) {
        writableDatabase.update(
            "playlists",
            playlist.toContentValues(),
            "id = ?",
            arrayOf(playlist.id.toString())
        )
    }

    fun updatePlaylistSyncMeta(
        playlistId: Long,
        liveCount: Int,
        movieCount: Int,
        seriesCount: Int,
        status: String? = null,
        expDate: String? = null,
        maxConnections: String? = null
    ) {
        val values = ContentValues().apply {
            put("last_synced", System.currentTimeMillis())
            put("live_count", liveCount)
            put("movie_count", movieCount)
            put("series_count", seriesCount)
            if (status != null) put("status", status)
            if (expDate != null) put("exp_date", expDate)
            if (maxConnections != null) put("max_connections", maxConnections)
        }
        writableDatabase.update("playlists", values, "id = ?", arrayOf(playlistId.toString()))
    }

    fun deletePlaylist(id: Long) {
        writableDatabase.delete("playlists", "id = ?", arrayOf(id.toString()))
    }

    fun getPlaylist(id: Long): Playlist? {
        readableDatabase.rawQuery("SELECT * FROM playlists WHERE id = ?", arrayOf(id.toString()))
            .use { c ->
                return if (c.moveToFirst()) c.toPlaylist() else null
            }
    }

    fun getAllPlaylists(): List<Playlist> {
        val list = ArrayList<Playlist>()
        readableDatabase.rawQuery("SELECT * FROM playlists ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) list.add(c.toPlaylist())
        }
        return list
    }

    // ---- Bulk Stream Replacement ----

    fun replaceStreams(
        playlistId: Long,
        type: StreamType? = null,
        insertAction: (insertRow: (StreamItem) -> Unit) -> Unit
    ): Int {
        var count = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (type == null) {
                db.delete("streams", "playlist_id = ?", arrayOf(playlistId.toString()))
            } else {
                db.delete(
                    "streams",
                    "playlist_id = ? AND type = ?",
                    arrayOf(playlistId.toString(), type.value)
                )
            }

            val sql = """
                INSERT INTO streams (
                    playlist_id, stream_id, type, name, category_id, category_name,
                    icon_url, stream_url, container_ext, tvg_id, user_agent, referrer,
                    rating, plot, release_date, genre
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()

            val stmt = db.compileStatement(sql)
            try {
                insertAction { item ->
                    stmt.clearBindings()
                    stmt.bindLong(1, playlistId)
                    stmt.bindString(2, item.streamId)
                    stmt.bindString(3, item.type.value)
                    stmt.bindString(4, item.name)
                    stmt.bindString(5, item.categoryId)
                    stmt.bindString(6, item.categoryName)
                    stmt.bindString(7, item.iconUrl)
                    stmt.bindString(8, item.streamUrl)
                    stmt.bindString(9, item.containerExt)
                    stmt.bindString(10, item.tvgId)
                    stmt.bindString(11, item.userAgent)
                    stmt.bindString(12, item.referrer)
                    stmt.bindString(13, item.rating)
                    stmt.bindString(14, item.plot)
                    stmt.bindString(15, item.releaseDate)
                    stmt.bindString(16, item.genre)
                    stmt.executeInsert()
                    count++
                }
            } finally {
                stmt.close()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return count
    }

    // ---- Queries ----

    fun getCategories(playlistId: Long, type: StreamType): List<Category> {
        val list = ArrayList<Category>()
        val sql = """
            SELECT category_id, category_name, COUNT(*) as cnt
            FROM streams
            WHERE playlist_id = ? AND type = ?
            GROUP BY category_id, category_name
            ORDER BY category_name COLLATE NOCASE ASC
        """.trimIndent()
        readableDatabase.rawQuery(sql, arrayOf(playlistId.toString(), type.value)).use { c ->
            while (c.moveToNext()) {
                list.add(
                    Category(
                        id = c.getString(0),
                        name = c.getString(1).ifBlank { "Uncategorized" },
                        count = c.getInt(2)
                    )
                )
            }
        }
        return list
    }

    fun getStreams(
        playlistId: Long,
        type: StreamType,
        categoryId: String? = null,
        query: String = "",
        limit: Int = 5000
    ): List<StreamItem> {
        val args = ArrayList<String>()
        val where = StringBuilder("s.playlist_id = ? AND s.type = ?")
        args.add(playlistId.toString())
        args.add(type.value)

        if (categoryId != null && categoryId != CAT_ALL && categoryId != CAT_RECENT) {
            where.append(" AND s.category_id = ?")
            args.add(categoryId)
        }

        if (query.isNotBlank()) {
            where.append(" AND s.name LIKE ?")
            args.add("%${query.trim()}%")
        }

        val isRecent = categoryId == CAT_RECENT
        val joinRecent = if (isRecent) {
            "INNER JOIN recent r ON r.playlist_id = s.playlist_id AND r.stream_id = s.stream_id AND r.type = s.type"
        } else {
            "LEFT JOIN recent r ON r.playlist_id = s.playlist_id AND r.stream_id = s.stream_id AND r.type = s.type"
        }
        val orderBy = if (isRecent) "r.played_at DESC" else "s.id ASC"

        val sql = """
            SELECT s.*,
                   CASE WHEN f.stream_id IS NOT NULL THEN 1 ELSE 0 END AS is_fav,
                   COALESCE(r.position_ms, 0) AS pos_ms
            FROM streams s
            LEFT JOIN favorites f ON f.playlist_id = s.playlist_id AND f.stream_id = s.stream_id AND f.type = s.type
            $joinRecent
            WHERE $where
            ORDER BY $orderBy
            LIMIT $limit
        """.trimIndent()

        val result = ArrayList<StreamItem>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) result.add(c.toStreamItem())
        }
        return result
    }

    fun getFavoriteStreams(playlistId: Long, query: String = ""): List<StreamItem> {
        val args = ArrayList<String>()
        args.add(playlistId.toString())
        val searchClause = if (query.isNotBlank()) {
            args.add("%${query.trim()}%")
            "AND s.name LIKE ?"
        } else {
            ""
        }

        val sql = """
            SELECT s.*, 1 AS is_fav, COALESCE(r.position_ms, 0) AS pos_ms
            FROM streams s
            INNER JOIN favorites f ON f.playlist_id = s.playlist_id AND f.stream_id = s.stream_id AND f.type = s.type
            LEFT JOIN recent r ON r.playlist_id = s.playlist_id AND r.stream_id = s.stream_id AND r.type = s.type
            WHERE s.playlist_id = ? $searchClause
            ORDER BY s.type ASC, s.name COLLATE NOCASE ASC
        """.trimIndent()

        val result = ArrayList<StreamItem>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) result.add(c.toStreamItem())
        }
        return result
    }

    fun countStreamsByType(playlistId: Long, type: StreamType): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM streams WHERE playlist_id = ? AND type = ?",
            arrayOf(playlistId.toString(), type.value)
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    // ---- Favorites ----

    fun setFavorite(playlistId: Long, streamId: String, type: StreamType, favorite: Boolean) {
        if (favorite) {
            val values = ContentValues().apply {
                put("playlist_id", playlistId)
                put("stream_id", streamId)
                put("type", type.value)
            }
            writableDatabase.insertWithOnConflict(
                "favorites",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        } else {
            writableDatabase.delete(
                "favorites",
                "playlist_id = ? AND stream_id = ? AND type = ?",
                arrayOf(playlistId.toString(), streamId, type.value)
            )
        }
    }

    fun isFavorite(playlistId: Long, streamId: String, type: StreamType): Boolean {
        readableDatabase.rawQuery(
            "SELECT 1 FROM favorites WHERE playlist_id = ? AND stream_id = ? AND type = ?",
            arrayOf(playlistId.toString(), streamId, type.value)
        ).use { c ->
            return c.moveToFirst()
        }
    }

    // ---- Recent / Resume Position ----

    fun recordPlayed(
        playlistId: Long,
        streamId: String,
        type: StreamType,
        positionMs: Long = 0L
    ) {
        val values = ContentValues().apply {
            put("playlist_id", playlistId)
            put("stream_id", streamId)
            put("type", type.value)
            put("position_ms", positionMs)
            put("played_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict(
            "recent",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getLastPosition(playlistId: Long, streamId: String, type: StreamType): Long {
        readableDatabase.rawQuery(
            "SELECT position_ms FROM recent WHERE playlist_id = ? AND stream_id = ? AND type = ?",
            arrayOf(playlistId.toString(), streamId, type.value)
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    fun clearHistory() {
        writableDatabase.delete("recent", null, null)
    }

    // ---- Mappers ----

    private fun Playlist.toContentValues() = ContentValues().apply {
        put("name", name)
        put("type", type.value)
        put("server_url", serverUrl)
        put("username", username)
        put("password", password)
        put("user_agent", userAgent)
        put("exp_date", expDate)
        put("status", status)
        put("max_connections", maxConnections)
        put("last_synced", lastSynced)
        put("live_count", liveCount)
        put("movie_count", movieCount)
        put("series_count", seriesCount)
    }

    private fun Cursor.toPlaylist() = Playlist(
        id = getLong(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        type = PlaylistType.fromValue(getString(getColumnIndexOrThrow("type"))),
        serverUrl = getString(getColumnIndexOrThrow("server_url")),
        username = getString(getColumnIndexOrThrow("username")),
        password = getString(getColumnIndexOrThrow("password")),
        userAgent = getString(getColumnIndexOrThrow("user_agent")),
        expDate = getString(getColumnIndexOrThrow("exp_date")),
        status = getString(getColumnIndexOrThrow("status")),
        maxConnections = getString(getColumnIndexOrThrow("max_connections")),
        lastSynced = getLong(getColumnIndexOrThrow("last_synced")),
        liveCount = getInt(getColumnIndexOrThrow("live_count")),
        movieCount = getInt(getColumnIndexOrThrow("movie_count")),
        seriesCount = getInt(getColumnIndexOrThrow("series_count"))
    )

    private fun Cursor.toStreamItem() = StreamItem(
        id = getLong(getColumnIndexOrThrow("id")),
        playlistId = getLong(getColumnIndexOrThrow("playlist_id")),
        streamId = getString(getColumnIndexOrThrow("stream_id")),
        type = StreamType.fromValue(getString(getColumnIndexOrThrow("type"))),
        name = getString(getColumnIndexOrThrow("name")),
        categoryId = getString(getColumnIndexOrThrow("category_id")),
        categoryName = getString(getColumnIndexOrThrow("category_name")),
        iconUrl = getString(getColumnIndexOrThrow("icon_url")),
        streamUrl = getString(getColumnIndexOrThrow("stream_url")),
        containerExt = getString(getColumnIndexOrThrow("container_ext")),
        tvgId = getString(getColumnIndexOrThrow("tvg_id")),
        userAgent = getString(getColumnIndexOrThrow("user_agent")),
        referrer = getString(getColumnIndexOrThrow("referrer")),
        rating = getString(getColumnIndexOrThrow("rating")),
        plot = getString(getColumnIndexOrThrow("plot")),
        releaseDate = getString(getColumnIndexOrThrow("release_date")),
        genre = getString(getColumnIndexOrThrow("genre")),
        isFavorite = getInt(getColumnIndexOrThrow("is_fav")) == 1,
        lastPositionMs = getLong(getColumnIndexOrThrow("pos_ms"))
    )

    companion object {
        private const val DB_NAME = "noorstream.db"
        private const val DB_VERSION = 1

        const val CAT_ALL = "__ALL__"
        const val CAT_RECENT = "__RECENT__"
    }
}
