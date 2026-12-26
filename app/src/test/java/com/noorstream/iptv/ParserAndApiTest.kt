package com.noorstream.iptv

import com.noorstream.iptv.data.api.XtreamClient
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.data.parser.M3uParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ParserAndApiTest {

    @Test
    fun parsesStandardM3uWithAttributesAndVlcOpts() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="news.1" tvg-logo="https://example.com/news.png" group-title="News, World",Channel One HD
            #EXTVLCOPT:http-user-agent=CustomAgent/2.0
            #EXTVLCOPT:http-referrer=https://ref.example.com
            http://stream.example.com/live/101.m3u8

            #EXTINF:-1 group-title="Movies",Sample Movie
            http://stream.example.com/movie/user/pass/55.mp4

            #EXTINF:-1,Fallback Channel
            #EXTGRP:Sports
            http://stream.example.com/live/sports.ts
        """.trimIndent()

        val items = mutableListOf<StreamItem>()
        val count = M3uParser.parse(ByteArrayInputStream(sample.toByteArray()), playlistId = 7L) {
            items.add(it)
        }

        assertEquals(3, count)

        val first = items[0]
        assertEquals("Channel One HD", first.name)
        assertEquals("News, World", first.categoryName)
        assertEquals("news.1", first.tvgId)
        assertEquals("https://example.com/news.png", first.iconUrl)
        assertEquals("CustomAgent/2.0", first.userAgent)
        assertEquals("https://ref.example.com", first.referrer)
        assertEquals(StreamType.LIVE, first.type)
        assertEquals("m3u8", first.containerExt)

        val second = items[1]
        assertEquals("Sample Movie", second.name)
        assertEquals(StreamType.MOVIE, second.type)
        assertEquals("mp4", second.containerExt)

        val third = items[2]
        assertEquals("Fallback Channel", third.name)
        assertEquals("Sports", third.categoryName)
        assertEquals(StreamType.LIVE, third.type)
    }

    @Test
    fun normalizesXtreamServerUrls() {
        assertEquals("http://example.com:8080", XtreamClient.normalizeServerUrl("example.com:8080/"))
        assertEquals(
            "https://panel.example.com",
            XtreamClient.normalizeServerUrl("https://panel.example.com/player_api.php?foo=bar")
        )
        assertEquals(
            "http://example.com:8080/live/alice/secret/42.m3u8",
            XtreamClient.buildLiveUrl("example.com:8080/", "alice", "secret", "42", "m3u8")
        )
        assertEquals(
            "http://example.com:8080/movie/alice/secret/99.mkv",
            XtreamClient.buildMovieUrl("http://example.com:8080", "alice", "secret", "99", "mkv")
        )
        assertEquals(
            "http://example.com:8080/series/alice/secret/123.mp4",
            XtreamClient.buildSeriesUrl("http://example.com:8080/", "alice", "secret", "123", "")
        )
    }

    @Test
    fun buildsValidXtreamApiUrl() {
        val url = XtreamClient.buildApiUrl(
            "example.com:8080",
            "user1",
            "pass2",
            "get_live_streams"
        )
        assertTrue(url.startsWith("http://example.com:8080/player_api.php?"))
        assertTrue(url.contains("username=user1"))
        assertTrue(url.contains("password=pass2"))
        assertTrue(url.contains("action=get_live_streams"))
    }
}
