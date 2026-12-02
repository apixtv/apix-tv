package com.apix.app

import com.apix.app.ui.Home.Movies.data.DashboardRefresh
import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardRefreshTest {
    private val baghdad = TimeZone.getTimeZone("Asia/Baghdad")
    private fun at(value: String) = Instant.parse(value).toEpochMilli()

    @Test fun refreshesExactlyAtBaghdadMidnight() {
        assertTrue(DashboardRefresh.isNewDay(at("2026-11-12T20:59:59Z"), at("2026-11-12T21:00:00Z"), baghdad))
    }
    @Test fun doesNotRefreshAtBaghdadNoon() {
        assertFalse(DashboardRefresh.isNewDay(at("2026-11-12T21:00:00Z"), at("2026-11-13T09:00:00Z"), baghdad))
    }
    @Test fun handlesBaghdadYearRollover() {
        assertTrue(DashboardRefresh.isNewDay(at("2026-12-31T20:59:59Z"), at("2026-12-31T21:00:00Z"), baghdad))
    }
    @Test fun schedulesToTheNextBaghdadMidnight() {
        assertEquals(60_000L, DashboardRefresh.delayUntilNextMidnight(at("2026-11-12T20:59:00Z"), baghdad))
    }
}
