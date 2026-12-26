package com.noorstream.iptv.data.model

enum class PlaylistType(val value: String) {
    XTREAM("xtream"),
    M3U_URL("m3u_url"),
    M3U_FILE("m3u_file");

    companion object {
        fun fromValue(value: String): PlaylistType =
            entries.firstOrNull { it.value == value } ?: M3U_URL
    }
}

enum class StreamType(val value: String) {
    LIVE("live"),
    MOVIE("movie"),
    SERIES("series");

    companion object {
        fun fromValue(value: String): StreamType =
            entries.firstOrNull { it.value == value } ?: LIVE
    }
}

data class Playlist(
    val id: Long = 0,
    val name: String,
    val type: PlaylistType,
    val serverUrl: String,
    val username: String = "",
    val password: String = "",
    val userAgent: String = "",
    val expDate: String = "",
    val status: String = "",
    val maxConnections: String = "",
    val lastSynced: Long = 0L,
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0
)

data class Category(
    val id: String,
    val name: String,
    val count: Int = 0
)

data class StreamItem(
    val id: Long = 0,
    val playlistId: Long,
    val streamId: String,
    val type: StreamType,
    val name: String,
    val categoryId: String,
    val categoryName: String,
    val iconUrl: String = "",
    val streamUrl: String = "",
    val containerExt: String = "",
    val tvgId: String = "",
    val userAgent: String = "",
    val referrer: String = "",
    val rating: String = "",
    val plot: String = "",
    val releaseDate: String = "",
    val genre: String = "",
    val isFavorite: Boolean = false,
    val lastPositionMs: Long = 0L
)

data class EpgProgram(
    val title: String,
    val description: String,
    val start: String,
    val end: String
)

data class SeriesDetails(
    val name: String,
    val cover: String,
    val plot: String,
    val genre: String,
    val rating: String,
    val releaseDate: String,
    val seasons: Map<String, List<EpisodeItem>>
)

data class EpisodeItem(
    val id: String,
    val episodeNum: Int,
    val title: String,
    val containerExt: String,
    val duration: String,
    val plot: String,
    val streamUrl: String,
    val seasonKey: String
)

data class XtreamAccountInfo(
    val status: String,
    val expDate: String,
    val maxConnections: String,
    val activeCons: String,
    val allowedOutputFormats: List<String>
)
