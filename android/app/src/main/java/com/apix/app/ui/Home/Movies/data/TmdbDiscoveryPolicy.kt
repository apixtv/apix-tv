package com.apix.app.ui.Home.Movies.data

/** Pure release-window rules shared by daily TMDb refresh and its unit tests. */
object TmdbDiscoveryPolicy {
    fun isRecent(date: String, startInclusive: String, today: String): Boolean =
        date.length >= 10 && date >= startInclusive && date <= today

    fun isUpcoming(date: String, today: String, endInclusive: String): Boolean =
        date.length >= 10 && date > today && date <= endInclusive

    fun isFreshMovie(releaseDate: String, startInclusive: String, today: String): Boolean =
        isRecent(releaseDate, startInclusive, today)

    fun isFreshSeries(firstAirDate: String, recentSeasonDate: String, startInclusive: String, today: String): Boolean =
        isRecent(firstAirDate, startInclusive, today) || isRecent(recentSeasonDate, startInclusive, today)

    fun isNewlyUpcoming(releaseDate: String, today: String, endInclusive: String): Boolean =
        isUpcoming(releaseDate, today, endInclusive)

    fun isOldPopularSeries(firstAirDate: String, recentSeasonDate: String, startInclusive: String, today: String): Boolean =
        !isFreshSeries(firstAirDate, recentSeasonDate, startInclusive, today)
}
