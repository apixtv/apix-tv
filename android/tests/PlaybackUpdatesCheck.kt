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
 println("PASS: metadata discoveries cannot restart or switch current playback")
}
