import com.apix.app.ui.Home.Movies.data.VidyPayload
fun main() {
 val payload = "gaOjJQ9p9SBOwaPfyWdoOxRhV2kV84OZDY0VPMyF0SCupDWFor8ugVZ_RIYddUB27LslwnpQiY5wliWBp9zs7-0VJay0ofk"
 check(VidyPayload.decode(payload,"regression-seed",155)=="""{"sources":[{"quality":"4K","url":"https://media.test/2160.m3u8"}]}""")
 check(runCatching { VidyPayload.decode(payload,"wrong-seed",155) }.isFailure)
 println("PASS: provider JavaScript fixed vector and invalid seed rejection")
}
