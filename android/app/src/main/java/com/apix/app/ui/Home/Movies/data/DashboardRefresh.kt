package com.apix.app.ui.Home.Movies.data

import java.util.Calendar
import java.util.TimeZone

/** Local civil-day boundary, not a rolling 24-hour or noon boundary. */
object DashboardRefresh {
    fun isNewDay(cachedAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
        if (cachedAt <= 0L) return true
        val midnight = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return cachedAt < midnight
    }
}