package com.noorstream.iptv.data

import android.content.Context
import android.content.SharedPreferences

class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("noorstream_prefs", Context.MODE_PRIVATE)

    var activePlaylistId: Long
        get() = prefs.getLong(KEY_ACTIVE_PLAYLIST, -1L)
        set(value) = prefs.edit().putLong(KEY_ACTIVE_PLAYLIST, value).apply()

    /** "m3u8" or "ts" */
    var liveStreamFormat: String
        get() = prefs.getString(KEY_LIVE_FORMAT, "m3u8") ?: "m3u8"
        set(value) = prefs.edit().putString(KEY_LIVE_FORMAT, value).apply()

    /** "low", "balanced", or "high" */
    var bufferProfile: String
        get() = prefs.getString(KEY_BUFFER_PROFILE, "balanced") ?: "balanced"
        set(value) = prefs.edit().putString(KEY_BUFFER_PROFILE, value).apply()

    /** true = hardware preferred (default), false = prefer software decoders */
    var hardwareDecoder: Boolean
        get() = prefs.getBoolean(KEY_HW_DECODER, true)
        set(value) = prefs.edit().putBoolean(KEY_HW_DECODER, value).apply()

    var defaultUserAgent: String
        get() = prefs.getString(KEY_USER_AGENT, DEFAULT_UA) ?: DEFAULT_UA
        set(value) = prefs.edit().putString(KEY_USER_AGENT, value.ifBlank { DEFAULT_UA }).apply()

    /** "system", "ar", or "en" */
    var language: String
        get() = prefs.getString(KEY_LANGUAGE, "system") ?: "system"
        set(value) = prefs.edit().putString(KEY_LANGUAGE, value).apply()

    companion object {
        private const val KEY_ACTIVE_PLAYLIST = "active_playlist_id"
        private const val KEY_LIVE_FORMAT = "live_stream_format"
        private const val KEY_BUFFER_PROFILE = "buffer_profile"
        private const val KEY_HW_DECODER = "hardware_decoder"
        private const val KEY_USER_AGENT = "default_user_agent"
        private const val KEY_LANGUAGE = "app_language"
        const val DEFAULT_UA = "NoorStream/1.0 (Android; IPTV Player)"
    }
}
