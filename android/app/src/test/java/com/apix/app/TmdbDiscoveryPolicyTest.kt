package com.apix.app

import com.apix.app.ui.Home.Movies.data.TmdbDiscoveryPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbDiscoveryPolicyTest {
    private val start = "2026-10-19"
    private val today = "2026-12-03"
    private val end = "2027-01-17"

    @Test fun freshTrendingMovieIsIncluded() {
        assertTrue(TmdbDiscoveryPolicy.isFreshMovie("2026-12-02", start, today))
    }
    @Test fun newlyPremieredSeriesIsIncluded() {
        assertTrue(TmdbDiscoveryPolicy.isFreshSeries("2026-11-29", "", start, today))
    }
    @Test fun oldSeriesWithRecentSeasonStartIsIncluded() {
        assertTrue(TmdbDiscoveryPolicy.isFreshSeries("2018-04-01", "2026-11-30", start, today))
    }
    @Test fun recentKoreanSeriesIsEligibleByItsReleaseDate() {
        assertTrue(TmdbDiscoveryPolicy.isFreshSeries("2026-11-15", "", start, today))
    }
    @Test fun futurePremiereIsClassifiedAsUpcoming() {
        assertTrue(TmdbDiscoveryPolicy.isNewlyUpcoming("2027-01-10", today, end))
    }
    @Test fun oldPopularShowWithoutNewSeasonIsNotFresh() {
        assertTrue(TmdbDiscoveryPolicy.isOldPopularSeries("2014-06-01", "2019-08-01", start, today))
        assertFalse(TmdbDiscoveryPolicy.isFreshSeries("2014-06-01", "2019-08-01", start, today))
    }
}
