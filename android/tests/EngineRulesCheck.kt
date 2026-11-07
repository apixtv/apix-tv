import com.apix.app.iptv.M3uParser
import com.apix.app.iptv.M3uPlaylist
import com.apix.app.iptv.M3uLiveSource

fun main() {
    val items = M3uParser.parse("""#EXTM3U
#EXTINF:-1 tvg-id="sports-1" tvg-logo="https://cdn.example/logo.png" group-title="Sport, live",Sports One
#EXTVLCOPT:http-user-agent=APiX
#EXTVLCOPT:http-referrer=https://example.test/
http://example.test/live/+ph/master.m3u8?v=abc
""")
    check(items.size == 1)
    check(items.single().id == "sports-1")
    check(items.single().group == "Sport, live")
    check(items.single().logo == "https://cdn.example/logo.png")
    check(items.single().url == "http://example.test/live/+ph/master.m3u8?v=abc")
    val categories = M3uLiveSource.categories(M3uPlaylist("list1", "My playlist", items))
    val channel = categories.single().channels?.values?.single() ?: error("Missing channel")
    check(channel.name == "Sports One")
    check(channel.androidStream?.headers?.get("User-Agent") == "APiX")
    check(channel.androidStream?.headers?.get("Referer") == "https://example.test/")
    check(channel.id == M3uLiveSource.categories(M3uPlaylist("list1", "My playlist", items)).single().channels?.values?.single()?.id)
    check(M3uParser.parse("<html>invalid playlist</html>").isEmpty())
    println("PASS: playlist metadata, raw URLs, provided headers, stable IDs, invalid input")
}