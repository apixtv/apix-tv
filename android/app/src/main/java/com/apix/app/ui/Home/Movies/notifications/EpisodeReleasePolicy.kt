package com.apix.app.ui.Home.Movies.notifications

object EpisodeReleasePolicy {
    fun isNew(previous: String, current: String): Boolean {
        fun coordinate(value: String): Pair<Int, Int>? {
            val parts = value.split(':')
            if (parts.size != 2) return null
            val season = parts[0].toIntOrNull() ?: return null
            val episode = parts[1].toIntOrNull() ?: return null
            return season to episode
        }
        val old = coordinate(previous) ?: return false // First check establishes a baseline.
        val next = coordinate(current) ?: return false
        return next.first > old.first || (next.first == old.first && next.second > old.second)
    }
}
