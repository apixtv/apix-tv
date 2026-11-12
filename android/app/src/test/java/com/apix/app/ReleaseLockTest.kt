package com.apix.app

import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.notifications.ReleaseNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseLockTest {
    @Test fun futureReleaseIsLocked() {
        assertTrue(ApixItem(id = "m", title = "x", releaseDate = "2026-12-20").isUnreleased("2026-11-12"))
    }
    @Test fun releasedTodayIsUnlocked() {
        assertFalse(ApixItem(id = "m", title = "x", releaseDate = "2026-11-12").isUnreleased("2026-11-12"))
    }
    @Test fun reminderFiresOnReleaseDayOnly() {
        val due = ReleaseNotifications.due(mapOf("movie:1" to "2026-11-12", "movie:2" to "2026-11-13"), "2026-11-12")
        assertEquals(listOf("movie:1"), due)
    }
}
