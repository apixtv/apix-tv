package com.apix.app

import com.apix.app.ui.Home.Movies.data.DashboardRefresh
import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardRefreshTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(value: String) = Instant.parse(value).toEpochMilli()
    @Test fun refreshesExactlyAtMidnight() {
        assertTrue(DashboardRefresh.isNewDay(at("2026-11-12T23:59:59Z"), at("2026-11-13T00:00:00Z"), utc))
    }
    @Test fun doesNotRefreshAtNoon() {
        assertFalse(DashboardRefresh.isNewDay(at("2026-11-13T00:00:00Z"), at("2026-11-13T12:00:00Z"), utc))
    }
    @Test fun handlesYearRollover() {
        assertTrue(DashboardRefresh.isNewDay(at("2026-12-31T23:59:59Z"), at("2027-01-01T00:00:00Z"), utc))
    }
}