package com.apix.pc.data

import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class WindowsChannelStreamTest {
    @Test
    fun incompleteWindowsStreamFallsBackToWorkingWebStream() {
        val channel = Channel.fromJson(JSONObject(
            """
            {
              "id":"channel-1",
              "name":"Main",
              "windows_stream":{"drm":{"scheme":"clearkey"}},
              "web_stream":{"url":"https://cdn.example/live.m3u8","headers":{"referer":"https://player.example"}}
            }
            """.trimIndent()
        ))
        assertEquals("https://cdn.example/live.m3u8", channel.effectiveStream?.url)
        assertEquals("https://player.example", channel.effectiveStream?.referer)
    }

    @Test
    fun validWindowsStreamTakesPriorityOverWebStream() {
        val channel = Channel.fromJson(JSONObject(
            """
            {
              "id":"channel-2",
              "name":"Windows",
              "windows_stream":{"url":"https://cdn.example/windows.m3u8"},
              "web_stream":{"url":"https://cdn.example/web.m3u8"}
            }
            """.trimIndent()
        ))
        assertEquals("https://cdn.example/windows.m3u8", channel.effectiveStream?.url)
    }

    @Test
    fun invalidStreamUrlsAreIgnored() {
        val channel = Channel.fromJson(JSONObject(
            """{"id":"channel-3","name":"Invalid","windows_stream":{"url":"file:///tmp/video.mp4"}}"""
        ))
        assertNull(channel.effectiveStream)
    }

    @Test
    fun detectsApixPngWithQueryString() {
        assertTrue(ExternalStreamResolver.isApixPayload("https://panel.example/apix.png"))
        assertTrue(ExternalStreamResolver.isApixPayload("https://panel.example/apix.png?channel=12"))
        assertFalse(ExternalStreamResolver.isApixPayload("https://cdn.example/live.m3u8"))
    }
}
