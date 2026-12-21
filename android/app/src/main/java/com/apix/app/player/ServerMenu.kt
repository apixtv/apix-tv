package com.apix.app.player

import com.apix.app.data.FallbackServer

/**
 * Two-level server menu, like the subtitle menu: first the main sources
 * («مصدر رئيسي 1»، «مصدر رئيسي 2»…), then the servers each one produced in the order
 * they were pulled («سيرفر متعدد 1»، «سيرفر متعدد 2»، «سيرفر 1080»، «سيرفر 720»).
 * Display only: the servers, their links and their order inside the player are unchanged.
 */
object ServerMenu {
    sealed class Row {
        /** A main source with its servers ([indices] point into the player's server list). */
        data class Group(val name: String, val indices: List<Int>) : Row()
        /** A server that belongs to no main source (live channels, legacy lists). */
        data class Single(val index: Int) : Row()
    }

    data class Entry(val index: Int, val label: String)

    fun hasGroups(servers: List<FallbackServer>): Boolean = servers.any { !it.group.isNullOrBlank() }

    private fun number(name: String): Int = Regex("""(\d+)""").find(name)?.value?.toIntOrNull() ?: Int.MAX_VALUE

    fun rows(servers: List<FallbackServer>): List<Row> {
        val groups = LinkedHashMap<String, MutableList<Int>>()
        val singles = mutableListOf<Int>()
        servers.forEachIndexed { i, s ->
            val g = s.group?.trim().orEmpty()
            if (g.isEmpty()) singles += i else groups.getOrPut(g) { mutableListOf() } += i
        }
        val grouped = groups.entries.sortedBy { number(it.key) }.map { Row.Group(it.key, it.value) }
        return grouped + singles.map { Row.Single(it) }
    }

    private fun isMulti(s: FallbackServer): Boolean {
        val q = s.qualities.orEmpty()
        return q.size > 1 || q.isEmpty() || q.all { it.quality <= 0 }
    }

    private fun bestQuality(s: FallbackServer): Int = s.qualities.orEmpty().maxOfOrNull { it.quality } ?: 0

    private fun qualityName(q: Int): String = when {
        q >= 2160 -> "4K"
        q > 0 -> "$q"
        else -> "تلقائي"
    }

    /** Servers of one main source: multi-quality first (as pulled), then single qualities, best first. */
    fun entries(servers: List<FallbackServer>, indices: List<Int>): List<Entry> {
        val multi = indices.filter { isMulti(servers[it]) }
        val single = indices.filterNot { isMulti(servers[it]) }.sortedByDescending { bestQuality(servers[it]) }
        val out = mutableListOf<Entry>()
        multi.forEachIndexed { n, i -> out += Entry(i, "سيرفر متعدد ${n + 1}") }
        val seen = HashMap<String, Int>()
        single.forEach { i ->
            val base = "سيرفر ${qualityName(bestQuality(servers[i]))}"
            val count = (seen[base] ?: 0) + 1
            seen[base] = count
            out += Entry(i, if (count == 1) base else "$base ($count)")
        }
        return out
    }
}
