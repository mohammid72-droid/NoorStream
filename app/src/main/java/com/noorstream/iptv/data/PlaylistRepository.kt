package com.noorstream.iptv.data

import android.content.Context
import android.net.Uri
import com.noorstream.iptv.NoorStreamApp
import com.noorstream.iptv.R
import com.noorstream.iptv.data.api.XtreamClient
import com.noorstream.iptv.data.db.AppDatabase
import com.noorstream.iptv.data.model.Playlist
import com.noorstream.iptv.data.model.PlaylistType
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.data.parser.M3uParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException

class PlaylistRepository(private val context: Context) {

    val db = AppDatabase(context)
    val prefs = AppPrefs(context)
    private val httpClient = NoorStreamApp.getHttpClient(context)

    fun createXtreamClient(): XtreamClient =
        XtreamClient(httpClient, prefs.defaultUserAgent)

    suspend fun syncPlaylist(
        playlist: Playlist,
        onProgress: (String) -> Unit = {}
    ): Playlist = withContext(Dispatchers.IO) {
        when (playlist.type) {
            PlaylistType.XTREAM -> syncXtream(playlist, onProgress)
            PlaylistType.M3U_URL -> syncM3uUrl(playlist, onProgress)
            PlaylistType.M3U_FILE -> syncM3uFile(playlist, onProgress)
        }
    }

    private fun syncXtream(playlist: Playlist, onProgress: (String) -> Unit): Playlist {
        val client = createXtreamClient()
        onProgress(context.getString(R.string.sync_authenticating))
        val info = client.authenticate(
            playlist.serverUrl,
            playlist.username,
            playlist.password,
            playlist.userAgent
        )

        val liveFormat = prefs.liveStreamFormat

        onProgress(context.getString(R.string.sync_live_channels))
        val liveCats = client.fetchCategories(playlist, "get_live_categories")
        val liveCount = db.replaceStreams(playlist.id, StreamType.LIVE) { insert ->
            client.streamLiveChannels(playlist, liveCats, liveFormat, insert)
        }

        onProgress(context.getString(R.string.sync_movies))
        val vodCats = runCatching { client.fetchCategories(playlist, "get_vod_categories") }
            .getOrDefault(emptyMap())
        val movieCount = runCatching {
            db.replaceStreams(playlist.id, StreamType.MOVIE) { insert ->
                client.streamVodMovies(playlist, vodCats, insert)
            }
        }.getOrDefault(0)

        onProgress(context.getString(R.string.sync_series))
        val seriesCats = runCatching { client.fetchCategories(playlist, "get_series_categories") }
            .getOrDefault(emptyMap())
        val seriesCount = runCatching {
            db.replaceStreams(playlist.id, StreamType.SERIES) { insert ->
                client.streamSeriesList(playlist, seriesCats, insert)
            }
        }.getOrDefault(0)

        db.updatePlaylistSyncMeta(
            playlistId = playlist.id,
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
            status = info.status,
            expDate = info.expDate,
            maxConnections = info.maxConnections
        )

        return db.getPlaylist(playlist.id) ?: playlist
    }

    private fun syncM3uUrl(playlist: Playlist, onProgress: (String) -> Unit): Playlist {
        onProgress(context.getString(R.string.sync_downloading_m3u))
        val req = Request.Builder()
            .url(playlist.serverUrl)
            .header("User-Agent", playlist.userAgent.ifBlank { prefs.defaultUserAgent })
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${resp.message}")
            }
            val body = resp.body ?: throw IOException("Empty playlist response")
            onProgress(context.getString(R.string.sync_parsing_m3u))
            db.replaceStreams(playlist.id, null) { insert ->
                M3uParser.parse(body.byteStream(), playlist.id, onItem = insert)
            }
        }

        val liveCount = db.countStreamsByType(playlist.id, StreamType.LIVE)
        val movieCount = db.countStreamsByType(playlist.id, StreamType.MOVIE)
        val seriesCount = db.countStreamsByType(playlist.id, StreamType.SERIES)
        db.updatePlaylistSyncMeta(playlist.id, liveCount, movieCount, seriesCount)
        return db.getPlaylist(playlist.id) ?: playlist
    }

    private fun syncM3uFile(playlist: Playlist, onProgress: (String) -> Unit): Playlist {
        onProgress(context.getString(R.string.sync_parsing_m3u))
        val uri = Uri.parse(playlist.serverUrl)
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException(context.getString(R.string.error_cannot_open_file))

        input.use { stream ->
            db.replaceStreams(playlist.id, null) { insert ->
                M3uParser.parse(stream, playlist.id, onItem = insert)
            }
        }

        val liveCount = db.countStreamsByType(playlist.id, StreamType.LIVE)
        val movieCount = db.countStreamsByType(playlist.id, StreamType.MOVIE)
        val seriesCount = db.countStreamsByType(playlist.id, StreamType.SERIES)
        db.updatePlaylistSyncMeta(playlist.id, liveCount, movieCount, seriesCount)
        return db.getPlaylist(playlist.id) ?: playlist
    }
}
