import com.apix.app.ui.Home.Movies.engine.FavoriteIdentity

fun main() {
    check(FavoriteIdentity.accountKey("") == null)
    check(FavoriteIdentity.accountKey("VIP-A") == FavoriteIdentity.accountKey(" vip-a "))
    check(FavoriteIdentity.accountKey("VIP-A") != FavoriteIdentity.accountKey("VIP-B"))
    check(FavoriteIdentity.canonicalId(315162, "MOVIE", "movies_foreign_315162") == "tmdb:movie:315162")
    check(FavoriteIdentity.canonicalId(1396, "SERIES", "series_foreign_1396") == "tmdb:series:1396")
    check(FavoriteIdentity.canonicalId(1396, "ANIME", "anime_1396") == "tmdb:anime:1396")
    check(FavoriteIdentity.canonicalId(0, "MOVIE", "collection:86311") == "collection:86311")
    check(runCatching { FavoriteIdentity.canonicalId(0, "MOVIE", "unknown") }.isFailure)
    check(FavoriteIdentity.canonicalId(0, "MOVIE", "tmdb:movie:155") == "tmdb:movie:155")
    check(FavoriteIdentity.tmdbId(0, "series_foreign_1396") == 1396)
    println("PASS: VIP account separation, no guest bucket, canonical TMDB identities and collections")
}
