import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.notifications.EpisodeReleasePolicy

fun main() {
    val movie = "/3/discover/movie?with_companies=178464&sort_by=popularity.desc"
    check(BrowseRules.orderedPath(movie, ApixSort.NEWEST, 2) == "/3/discover/movie?with_companies=178464&sort_by=primary_release_date.desc&page=2")
    check(BrowseRules.orderedPath(movie, ApixSort.OLDEST, 3).contains("sort_by=primary_release_date.asc&page=3"))
    check(BrowseRules.orderedPath(movie, ApixSort.POPULAR, 4).contains("sort_by=popularity.desc&page=4"))
    val tv = "/3/discover/tv?with_networks=213&with_genres=16&with_original_language=ja"
    check(BrowseRules.orderedPath(tv, ApixSort.NEWEST, 1) == tv + "&sort_by=first_air_date.desc&page=1")
    check(BrowseRules.orderedPath(tv, ApixSort.OLDEST, 1).contains("sort_by=first_air_date.asc"))
    check(BrowseRules.studioKey("netflix", ApixKind.MOVIE) != BrowseRules.studioKey("netflix", ApixKind.SERIES))
    check(BrowseRules.append(listOf("1", "2"), listOf("2", "3")) { it } == listOf("1", "2", "3"))
    check(!EpisodeReleasePolicy.isNew("", "1:10"))
    check(EpisodeReleasePolicy.isNew("1:9", "1:10"))
    check(EpisodeReleasePolicy.isNew("1:10", "2:1"))
    check(!EpisodeReleasePolicy.isNew("2:1", "2:1"))
    check(!EpisodeReleasePolicy.isNew("2:1", "1:10"))
    println("PASS: company page/filter isolation, three TIMPD sort modes, anime filters, append deduplication and episode alert baselines")
}
