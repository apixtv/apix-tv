package com.apix.pc.player

import com.apix.pc.data.StreamSpec
import com.apix.pc.player.subtitles.SubtitleCues
import com.apix.pc.player.vlc.HeaderProxy
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayerParsingTest {
    @Test fun masterPlaylistListsOneEntryPerHeightHighestFirst() {
        val m = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            360/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            1080/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080
            1080b/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,AVERAGE-BANDWIDTH=2000000,RESOLUTION=1280x720
            720/index.m3u8
        """.trimIndent()
        val q = HlsQualities.parse("https://cdn.example/uwu/playlist.txt", m)
        assertEquals(listOf(1080, 720, 360), q.map { it.height })
        assertEquals("https://cdn.example/uwu/1080/index.m3u8", q.first().url)
        assertEquals(2_500_000, q[1].bandwidth)
    }

    @Test fun proxyRewritesSegmentsAndKeys() {
        val out = HeaderProxy.rewrite("tok", "https://a.b/live/master.txt", "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\nseg1.ts\n")
        val lines = out.lines()
        assertTrue(lines[1].contains("URI=\"http://127.0.0.1:"))
        assertTrue(lines[2].startsWith("http://127.0.0.1:") && lines[2].contains("/p/tok?u="))
    }

    @Test fun srtAndVttParse() {
        val srt = "1\n00:00:01,000 --> 00:00:02,500\n<i>مرحبا</i>\n\n2\n00:00:03,000 --> 00:00:04,000\nثانية\n"
        val c = SubtitleCues.parse(srt)
        assertEquals(2, c.size)
        assertEquals("مرحبا", SubtitleCues.at(c, 1500))
        assertEquals(null, SubtitleCues.at(c, 2700))
        val vtt = "WEBVTT\n\n00:01.000 --> 00:02.000\nhello\n"
        assertEquals("hello", SubtitleCues.at(SubtitleCues.parse(vtt), 1200))
    }

    @Test fun androidStyleStreamConfigParses() {
        val j = JSONObject("""{"url":"https://x/y.m3u8","headers":{"userAgent":"UA","referer":"https://r/"},
            "customHeaders":[{"key":"X-Token","value":"abc"}],"drmScheme":"clearkey","drmKeyId":"k","drmKey":"v",
            "servers":[{"name":"S2","url":"https://s2"}],"fallbackServers":[{"id":"1","name":"F","url":"https://f"}],
            "audioSources":[{"name":"عربي","url":"https://a"}],"subtitleUrl":"https://sub.srt"}""")
        val s = StreamSpec.fromJson(j)!!
        assertEquals("abc", s.customHeaders!!["X-Token"])
        assertEquals("k", s.drmKeyId)
        assertEquals(1, s.servers.size); assertEquals(1, s.fallbackServers.size); assertEquals(1, s.audioSources.size)
        assertEquals("https://sub.srt", s.subtitleUrl)
    }
}
