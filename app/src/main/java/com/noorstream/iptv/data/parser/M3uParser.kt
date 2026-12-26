package com.noorstream.iptv.data.parser

import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest

/**
 * Streaming O(1)-memory M3U / M3U8 playlist parser.
 * Supports:
 * - #EXTINF attributes: tvg-id, tvg-name, tvg-logo, group-title, http-user-agent, http-referrer
 * - #EXTGRP group override
 * - #EXTVLCOPT:http-user-agent / http-referrer
 * - Heuristic Live vs Movie detection for VOD links
 */
object M3uParser {

    private val ATTR_REGEX = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v")

    fun parse(
        inputStream: InputStream,
        playlistId: Long,
        defaultGroup: String = "General",
        onItem: (StreamItem) -> Unit
    ): Int {
        var count = 0
        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 16 * 1024).use { reader ->
            var pendingName: String? = null
            var pendingGroup: String = defaultGroup
            var pendingLogo = ""
            var pendingTvgId = ""
            var pendingUserAgent = ""
            var pendingReferrer = ""
            var pendingType: StreamType? = null

            var rawLine = reader.readLine()
            while (rawLine != null) {
                val line = rawLine.trim().removePrefix("\uFEFF")
                rawLine = reader.readLine()
                if (line.isEmpty() || line.startsWith("#EXTM3U")) continue

                when {
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val commaIdx = findTitleComma(line)
                        val headerPart = if (commaIdx >= 0) line.substring(0, commaIdx) else line
                        val titlePart = if (commaIdx >= 0) line.substring(commaIdx + 1).trim() else ""

                        val attrs = extractAttributes(headerPart)
                        pendingTvgId = attrs["tvg-id"].orEmpty()
                        pendingLogo = attrs["tvg-logo"].orEmpty()
                        pendingGroup = attrs["group-title"]?.trim().takeUnless { it.isNullOrEmpty() }
                            ?: defaultGroup
                        pendingUserAgent = attrs["http-user-agent"] ?: attrs["user-agent"].orEmpty()
                        pendingReferrer = attrs["http-referrer"] ?: attrs["referrer"].orEmpty()
                        val tvgName = attrs["tvg-name"].orEmpty().trim()
                        pendingName = titlePart.ifEmpty { tvgName }.ifEmpty { "Channel ${count + 1}" }
                        pendingType = when (attrs["type"]?.lowercase()) {
                            "movie", "vod" -> StreamType.MOVIE
                            "series" -> StreamType.SERIES
                            else -> null
                        }
                    }

                    line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                        val grp = line.substringAfter(':').trim()
                        if (grp.isNotEmpty()) pendingGroup = grp
                    }

                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = line.substringAfter(':').trim()
                        when {
                            opt.startsWith("http-user-agent=", ignoreCase = true) -> {
                                pendingUserAgent = opt.substringAfter('=')
                            }
                            opt.startsWith("http-referrer=", ignoreCase = true) ||
                                opt.startsWith("http-referer=", ignoreCase = true) -> {
                                pendingReferrer = opt.substringAfter('=')
                            }
                        }
                    }

                    line.startsWith("#") -> {
                        // Skip unknown directives
                    }

                    else -> {
                        // Stream URL line
                        if (line.contains("://") || line.startsWith("/")) {
                            val name = pendingName ?: extractFallbackName(line, count + 1)
                            val group = pendingGroup.ifBlank { defaultGroup }
                            val type = pendingType ?: detectStreamType(line, group)
                            val ext = extractExtension(line)
                            val stableId = hashId("$name|$line")

                            onItem(
                                StreamItem(
                                    playlistId = playlistId,
                                    streamId = stableId,
                                    type = type,
                                    name = name,
                                    categoryId = group,
                                    categoryName = group,
                                    iconUrl = pendingLogo,
                                    streamUrl = line,
                                    containerExt = ext,
                                    tvgId = pendingTvgId,
                                    userAgent = pendingUserAgent,
                                    referrer = pendingReferrer
                                )
                            )
                            count++
                        }

                        // Reset state for next entry
                        pendingName = null
                        pendingGroup = defaultGroup
                        pendingLogo = ""
                        pendingTvgId = ""
                        pendingUserAgent = ""
                        pendingReferrer = ""
                        pendingType = null
                    }
                }
            }
        }
        return count
    }

    /** Finds the comma separating #EXTINF attributes from the channel title (ignoring commas inside quotes). */
    private fun findTitleComma(line: String): Int {
        var inQuotes = false
        var quoteChar = '"'
        for (i in line.indices) {
            val ch = line[i]
            if ((ch == '"' || ch == '\'') && (i == 0 || line[i - 1] != '\\')) {
                if (!inQuotes) {
                    inQuotes = true
                    quoteChar = ch
                } else if (ch == quoteChar) {
                    inQuotes = false
                }
            } else if (ch == ',' && !inQuotes) {
                return i
            }
        }
        return -1
    }

    private fun extractAttributes(header: String): Map<String, String> {
        val map = HashMap<String, String>()
        ATTR_REGEX.findAll(header).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2]
                .ifEmpty { match.groupValues[3] }
                .ifEmpty { match.groupValues[4] }
            map[key] = value
        }
        return map
    }

    internal fun detectStreamType(url: String, group: String): StreamType {
        val lowerUrl = url.lowercase().substringBefore('?')
        val ext = lowerUrl.substringAfterLast('.', "")
        val lowerGroup = group.lowercase()
        if (lowerUrl.contains("/series/") || lowerGroup.contains("series") || lowerGroup.contains("مسلسل")) {
            return if (lowerUrl.contains("/series/")) StreamType.MOVIE else StreamType.LIVE
        }
        if (lowerUrl.contains("/movie/") || ext in VIDEO_EXTS) {
            return StreamType.MOVIE
        }
        return StreamType.LIVE
    }

    internal fun extractExtension(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val lastSeg = path.substringAfterLast('/')
        return if (lastSeg.contains('.')) lastSeg.substringAfterLast('.').lowercase() else ""
    }

    private fun extractFallbackName(url: String, index: Int): String {
        val lastSeg = url.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
        return lastSeg.takeIf { it.isNotBlank() } ?: "Stream $index"
    }

    internal fun hashId(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(16)
        for (i in 0 until 8) {
            hex.append(String.format("%02x", digest[i]))
        }
        return hex.toString()
    }
}
