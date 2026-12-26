package com.noorstream.iptv.data.api

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import com.noorstream.iptv.data.model.EpgProgram
import com.noorstream.iptv.data.model.EpisodeItem
import com.noorstream.iptv.data.model.Playlist
import com.noorstream.iptv.data.model.SeriesDetails
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.data.model.XtreamAccountInfo
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight Xtream Codes API client using OkHttp + Android streaming JsonReader.
 * Streams large channel arrays without loading multi-megabyte JSON trees into heap.
 */
class XtreamClient(
    private val httpClient: OkHttpClient,
    private val defaultUserAgent: String
) {

    fun authenticate(
        serverUrl: String,
        username: String,
        password: String,
        userAgent: String = ""
    ): XtreamAccountInfo {
        val url = buildApiUrl(serverUrl, username, password, null)
        val body = executeString(url, userAgent)
        val root = JSONObject(body)
        val userInfo = root.optJSONObject("user_info")
            ?: throw IOException("Invalid Xtream response: missing user_info")

        val auth = userInfo.optInt("auth", 0)
        val status = userInfo.optString("status", "Unknown")
        if (auth == 0 && !status.equals("Active", ignoreCase = true)) {
            throw IOException("Authentication failed (status: $status)")
        }

        val expTimestamp = userInfo.optString("exp_date", "")
        val expReadable = formatExpDate(expTimestamp)
        val maxCons = userInfo.optString("max_connections", "")
        val activeCons = userInfo.optString("active_cons", "")
        val formats = mutableListOf<String>()
        val formatsArr = userInfo.optJSONArray("allowed_output_formats")
        if (formatsArr != null) {
            for (i in 0 until formatsArr.length()) {
                formats.add(formatsArr.optString(i))
            }
        }

        return XtreamAccountInfo(
            status = status,
            expDate = expReadable,
            maxConnections = maxCons,
            activeCons = activeCons,
            allowedOutputFormats = formats
        )
    }

    fun fetchCategories(playlist: Playlist, action: String): Map<String, String> {
        val url = buildApiUrl(playlist.serverUrl, playlist.username, playlist.password, action)
        val map = HashMap<String, String>()
        executeStream(url, playlist.userAgent) { reader ->
            if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                reader.skipValue()
                return@executeStream
            }
            reader.beginArray()
            while (reader.hasNext()) {
                var id = ""
                var name = ""
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "category_id" -> id = reader.nextStringOrEmpty()
                        "category_name" -> name = reader.nextStringOrEmpty()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                if (id.isNotEmpty()) map[id] = name.ifBlank { "General" }
            }
            reader.endArray()
        }
        return map
    }

    fun streamLiveChannels(
        playlist: Playlist,
        categories: Map<String, String>,
        liveFormat: String,
        onItem: (StreamItem) -> Unit
    ): Int {
        val url = buildApiUrl(playlist.serverUrl, playlist.username, playlist.password, "get_live_streams")
        val base = normalizeServerUrl(playlist.serverUrl)
        var count = 0

        executeStream(url, playlist.userAgent) { reader ->
            if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                reader.skipValue()
                return@executeStream
            }
            reader.beginArray()
            while (reader.hasNext()) {
                var streamId = ""
                var name = ""
                var icon = ""
                var catId = ""
                var epgId = ""

                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "stream_id" -> streamId = reader.nextStringOrEmpty()
                        "name" -> name = reader.nextStringOrEmpty()
                        "stream_icon" -> icon = reader.nextStringOrEmpty()
                        "category_id" -> catId = reader.nextStringOrEmpty()
                        "epg_channel_id" -> epgId = reader.nextStringOrEmpty()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                if (streamId.isNotEmpty() && name.isNotEmpty()) {
                    val catName = categories[catId] ?: "Live"
                    val streamUrl = buildLiveUrl(base, playlist.username, playlist.password, streamId, liveFormat)
                    onItem(
                        StreamItem(
                            playlistId = playlist.id,
                            streamId = streamId,
                            type = StreamType.LIVE,
                            name = name,
                            categoryId = catId.ifEmpty { "0" },
                            categoryName = catName,
                            iconUrl = icon,
                            streamUrl = streamUrl,
                            containerExt = liveFormat,
                            tvgId = epgId,
                            userAgent = playlist.userAgent
                        )
                    )
                    count++
                }
            }
            reader.endArray()
        }
        return count
    }

    fun streamVodMovies(
        playlist: Playlist,
        categories: Map<String, String>,
        onItem: (StreamItem) -> Unit
    ): Int {
        val url = buildApiUrl(playlist.serverUrl, playlist.username, playlist.password, "get_vod_streams")
        val base = normalizeServerUrl(playlist.serverUrl)
        var count = 0

        executeStream(url, playlist.userAgent) { reader ->
            if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                reader.skipValue()
                return@executeStream
            }
            reader.beginArray()
            while (reader.hasNext()) {
                var streamId = ""
                var name = ""
                var icon = ""
                var catId = ""
                var ext = "mp4"
                var rating = ""

                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "stream_id" -> streamId = reader.nextStringOrEmpty()
                        "name" -> name = reader.nextStringOrEmpty()
                        "stream_icon" -> icon = reader.nextStringOrEmpty()
                        "category_id" -> catId = reader.nextStringOrEmpty()
                        "container_extension" -> ext = reader.nextStringOrEmpty().ifBlank { "mp4" }
                        "rating" -> rating = reader.nextStringOrEmpty()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                if (streamId.isNotEmpty() && name.isNotEmpty()) {
                    val catName = categories[catId] ?: "Movies"
                    val streamUrl = buildMovieUrl(base, playlist.username, playlist.password, streamId, ext)
                    onItem(
                        StreamItem(
                            playlistId = playlist.id,
                            streamId = streamId,
                            type = StreamType.MOVIE,
                            name = name,
                            categoryId = catId.ifEmpty { "0" },
                            categoryName = catName,
                            iconUrl = icon,
                            streamUrl = streamUrl,
                            containerExt = ext,
                            rating = rating,
                            userAgent = playlist.userAgent
                        )
                    )
                    count++
                }
            }
            reader.endArray()
        }
        return count
    }

    fun streamSeriesList(
        playlist: Playlist,
        categories: Map<String, String>,
        onItem: (StreamItem) -> Unit
    ): Int {
        val url = buildApiUrl(playlist.serverUrl, playlist.username, playlist.password, "get_series")
        var count = 0

        executeStream(url, playlist.userAgent) { reader ->
            if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                reader.skipValue()
                return@executeStream
            }
            reader.beginArray()
            while (reader.hasNext()) {
                var seriesId = ""
                var name = ""
                var cover = ""
                var catId = ""
                var rating = ""
                var plot = ""
                var releaseDate = ""
                var genre = ""

                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "series_id" -> seriesId = reader.nextStringOrEmpty()
                        "name" -> name = reader.nextStringOrEmpty()
                        "cover" -> cover = reader.nextStringOrEmpty()
                        "category_id" -> catId = reader.nextStringOrEmpty()
                        "rating" -> rating = reader.nextStringOrEmpty()
                        "plot" -> plot = reader.nextStringOrEmpty()
                        "releaseDate", "release_date" -> releaseDate = reader.nextStringOrEmpty()
                        "genre" -> genre = reader.nextStringOrEmpty()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                if (seriesId.isNotEmpty() && name.isNotEmpty()) {
                    val catName = categories[catId] ?: "Series"
                    onItem(
                        StreamItem(
                            playlistId = playlist.id,
                            streamId = seriesId,
                            type = StreamType.SERIES,
                            name = name,
                            categoryId = catId.ifEmpty { "0" },
                            categoryName = catName,
                            iconUrl = cover,
                            rating = rating,
                            plot = plot,
                            releaseDate = releaseDate,
                            genre = genre,
                            userAgent = playlist.userAgent
                        )
                    )
                    count++
                }
            }
            reader.endArray()
        }
        return count
    }

    fun fetchSeriesDetails(playlist: Playlist, seriesId: String): SeriesDetails {
        val url = buildApiUrl(
            playlist.serverUrl,
            playlist.username,
            playlist.password,
            "get_series_info",
            mapOf("series_id" to seriesId)
        )
        val root = JSONObject(executeString(url, playlist.userAgent))
        val info = root.optJSONObject("info") ?: JSONObject()
        val episodesObj = root.optJSONObject("episodes") ?: JSONObject()
        val base = normalizeServerUrl(playlist.serverUrl)

        val seasonsMap = linkedMapOf<String, List<EpisodeItem>>()
        val keys = episodesObj.keys().asSequence().toList()
            .sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }

        for (seasonKey in keys) {
            val arr = episodesObj.optJSONArray(seasonKey) ?: continue
            val list = ArrayList<EpisodeItem>(arr.length())
            for (i in 0 until arr.length()) {
                val ep = arr.optJSONObject(i) ?: continue
                val id = ep.optString("id", "")
                if (id.isEmpty()) continue
                val epNum = ep.optInt("episode_num", i + 1)
                val title = ep.optString("title", "Episode $epNum")
                val ext = ep.optString("container_extension", "mp4").ifBlank { "mp4" }
                val epInfo = ep.optJSONObject("info")
                val duration = epInfo?.optString("duration", "").orEmpty()
                val plot = epInfo?.optString("plot", "").orEmpty()
                val streamUrl = buildSeriesUrl(base, playlist.username, playlist.password, id, ext)

                list.add(
                    EpisodeItem(
                        id = id,
                        episodeNum = epNum,
                        title = title,
                        containerExt = ext,
                        duration = duration,
                        plot = plot,
                        streamUrl = streamUrl,
                        seasonKey = seasonKey
                    )
                )
            }
            if (list.isNotEmpty()) seasonsMap[seasonKey] = list
        }

        return SeriesDetails(
            name = info.optString("name", ""),
            cover = info.optString("cover", ""),
            plot = info.optString("plot", ""),
            genre = info.optString("genre", ""),
            rating = info.optString("rating", ""),
            releaseDate = info.optString("releaseDate", info.optString("release_date", "")),
            seasons = seasonsMap
        )
    }

    fun fetchShortEpg(playlist: Playlist, streamId: String, limit: Int = 4): List<EpgProgram> {
        val url = buildApiUrl(
            playlist.serverUrl,
            playlist.username,
            playlist.password,
            "get_short_epg",
            mapOf("stream_id" to streamId, "limit" to limit.toString())
        )
        return try {
            val root = JSONObject(executeString(url, playlist.userAgent))
            val listings: JSONArray = root.optJSONArray("epg_listings") ?: return emptyList()
            val list = ArrayList<EpgProgram>(listings.length())
            for (i in 0 until listings.length()) {
                val obj = listings.optJSONObject(i) ?: continue
                val title = decodeBase64Safe(obj.optString("title", ""))
                val desc = decodeBase64Safe(obj.optString("description", ""))
                val start = obj.optString("start", "")
                val end = obj.optString("end", "")
                if (title.isNotBlank()) {
                    list.add(EpgProgram(title, desc, start, end))
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun executeString(url: String, userAgent: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { defaultUserAgent })
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${resp.message}")
            }
            return resp.body?.string() ?: throw IOException("Empty server response")
        }
    }

    private fun executeStream(
        url: String,
        userAgent: String,
        block: (JsonReader) -> Unit
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { defaultUserAgent })
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${resp.message}")
            }
            val body = resp.body ?: throw IOException("Empty server response")
            JsonReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                reader.isLenient = true
                block(reader)
            }
        }
    }

    private fun JsonReader.nextStringOrEmpty(): String {
        return when (peek()) {
            JsonToken.STRING -> nextString()
            JsonToken.NUMBER -> nextString()
            JsonToken.BOOLEAN -> nextBoolean().toString()
            JsonToken.NULL -> {
                nextNull()
                ""
            }
            else -> {
                skipValue()
                ""
            }
        }
    }

    private fun decodeBase64Safe(value: String): String {
        if (value.isBlank()) return ""
        return try {
            val decoded = String(Base64.decode(value, Base64.DEFAULT), Charsets.UTF_8).trim()
            if (decoded.isNotEmpty() && decoded.none { it.code < 0x09 }) decoded else value
        } catch (_: Exception) {
            value
        }
    }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            var url = raw.trim()
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                url = "http://$url"
            }
            // Strip any accidental /player_api.php suffix and trailing slashes
            url = url.substringBefore("/player_api.php").trimEnd('/')
            return url
        }

        fun buildApiUrl(
            serverUrl: String,
            username: String,
            password: String,
            action: String?,
            extraParams: Map<String, String> = emptyMap()
        ): String {
            val base = normalizeServerUrl(serverUrl) + "/player_api.php"
            val builder = base.toHttpUrlOrNull()?.newBuilder()
                ?: throw IllegalArgumentException("Invalid server URL: $serverUrl")
            builder.addQueryParameter("username", username.trim())
            builder.addQueryParameter("password", password.trim())
            if (!action.isNullOrBlank()) {
                builder.addQueryParameter("action", action)
            }
            extraParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
            return builder.build().toString()
        }

        fun buildLiveUrl(
            base: String,
            username: String,
            password: String,
            streamId: String,
            format: String
        ): String = "${normalizeServerUrl(base)}/live/${username.trim()}/${password.trim()}/$streamId.$format"

        fun buildMovieUrl(
            base: String,
            username: String,
            password: String,
            streamId: String,
            ext: String
        ): String = "${normalizeServerUrl(base)}/movie/${username.trim()}/${password.trim()}/$streamId.${ext.ifBlank { "mp4" }}"

        fun buildSeriesUrl(
            base: String,
            username: String,
            password: String,
            episodeId: String,
            ext: String
        ): String = "${normalizeServerUrl(base)}/series/${username.trim()}/${password.trim()}/$episodeId.${ext.ifBlank { "mp4" }}"

        fun formatExpDate(raw: String): String {
            val seconds = raw.toLongOrNull() ?: return if (raw.equals("null", true)) "Unlimited" else raw
            if (seconds <= 0L) return "Unlimited"
            return try {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(seconds * 1000L))
            } catch (_: Exception) {
                raw
            }
        }
    }
}
