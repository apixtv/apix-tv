import com.apix.app.data.*
import com.apix.app.player.PlaybackUpdates
fun main() {
 val original = PlayerConfig(url="https://video.test/primary.m3u8",title="Film",customHeaders=mapOf("Origin" to "https://vidy.st"))
 val incoming = original.copy(fallbackServers=listOf(FallbackServer(url="https://video.test/second.m3u8")),subtitles=listOf(SubtitleTrack("https://sub.test/ar.srt","ar")))
 check(PlaybackUpdates.sourceIdentity(original)==PlaybackUpdates.sourceIdentity(incoming))
 val active = original.copy(url="https://video.test/manually-selected.m3u8",subtitleUrl="file:///cached.srt",startPositionMs=100000)
 val updated = PlaybackUpdates.metadata(active,incoming)
 check(updated.url=="https://video.test/manually-selected.m3u8")
 check(updated.startPositionMs==100000L && updated.subtitleUrl=="file:///cached.srt")
 check(updated.fallbackServers?.single()?.url=="https://video.test/second.m3u8")
 check(PlaybackUpdates.sourceIdentity(original)!=PlaybackUpdates.sourceIdentity(original.copy(url="https://video.test/new.m3u8")))
 check(PlaybackUpdates.sourceIdentity(original)!=PlaybackUpdates.sourceIdentity(original.copy(customHeaders=mapOf("Origin" to "https://changed.test"))))
 val b = VideoQuality(name="720p", url="https://video.test/b720.m3u8", quality=720)
 val selectedB = active.copy(url=b.url, videoQualities=listOf(b))
 val discovered = incoming.copy(videoQualities=listOf(VideoQuality(name="1080p", url=original.url, quality=1080)), fallbackServers=listOf(FallbackServer(url="https://video.test/b1080.m3u8", qualities=listOf(b))))
 check(PlaybackUpdates.metadata(selectedB,discovered).videoQualities?.single()?.url==b.url)
 val merged = com.apix.app.ui.screens.mergeFallbackConfig(original,FallbackServer(url=b.url,qualities=listOf(b)))
 check(merged.videoQualities?.single()?.quality==720)
 val variants = listOf(1080,720,480).map { VideoQuality(name="${it}p",url="https://video.test/$it.m3u8",quality=it) }
 val singleServer = FallbackServer(name="السيرفر الرئيسي",url=variants.first().url,qualities=variants)
 check(com.apix.app.ui.screens.mergeFallbackConfig(original,singleServer).videoQualities?.map { it.quality }==listOf(1080,720,480))
 println("PASS: metadata discoveries cannot restart or switch current playback")
}
