package com.apix.app.ui.Home.Movies.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Occasion rail on the home and movies screens («أفلام رأس السنة»، «أفلام الهالوين»…).
 * An occasion is active from [WINDOW_DAYS] days before its date until [WINDOW_DAYS] days
 * after it; with no active occasion the rail is not shown at all.
 */
data class SeasonalEvent(
    val id: String,
    val title: String,
    /** Well-known films for this occasion: their TMDB keywords define the list. */
    val seeds: List<Pair<String, String>> = emptyList(),
    /** Keyword-name fragments (lower-case English, as TMDB names them) to pick from the seeds. */
    val keywordHints: List<String> = emptyList(),
    /** Used when no keyword was found: TMDB genre ids joined with "|". */
    val fallbackGenres: String = "10751",
)

object SeasonalEvents {
    const val WINDOW_DAYS = 5
    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Baghdad")

    val all: List<SeasonalEvent> = listOf(
        SeasonalEvent("new_year", "أفلام رأس السنة",
            seeds = listOf("New Year's Eve" to "2011", "About Time" to "2013", "When Harry Met Sally..." to "1989"),
            keywordHints = listOf("new year"), fallbackGenres = "10749|35"),
        SeasonalEvent("christmas", "أفلام الكريسماس",
            seeds = listOf("Home Alone" to "1990", "Elf" to "2003", "The Holiday" to "2006"),
            keywordHints = listOf("christmas", "santa claus"), fallbackGenres = "10751|35"),
        SeasonalEvent("halloween", "أفلام الهالوين",
            seeds = listOf("Halloween" to "1978", "Hocus Pocus" to "1993", "Trick 'r Treat" to "2007"),
            keywordHints = listOf("halloween"), fallbackGenres = "27"),
        SeasonalEvent("valentine", "أفلام عيد الحب",
            seeds = listOf("Valentine's Day" to "2010", "Love Actually" to "2003"),
            keywordHints = listOf("valentine"), fallbackGenres = "10749"),
        SeasonalEvent("mothers_day", "أفلام عيد الأم",
            seeds = listOf("Mother's Day" to "2016", "Lady Bird" to "2017"),
            keywordHints = listOf("mother's day", "mother daughter", "mother son"), fallbackGenres = "18|10751"),
        SeasonalEvent("eid_fitr", "أفلام عيد الفطر", fallbackGenres = "10751|35"),
        SeasonalEvent("eid_adha", "أفلام عيد الأضحى", fallbackGenres = "10751|35"),
    )

    /** Hour (Baghdad time) at which the occasion rail switches to the next day's films. */
    const val ROTATION_HOUR = 0

    /** Day counter for the rail's daily rotation; it ticks over at [ROTATION_HOUR]. */
    fun rotationDay(now: Calendar = Calendar.getInstance(zone)): Long {
        val c = now.clone() as Calendar
        c.add(Calendar.HOUR_OF_DAY, -ROTATION_HOUR)
        return dayNumber(c)
    }

    /**
     * The day's order of an occasion's films: a shuffle that is stable for one day and
     * different the next, so the rail shows new films every day without repeating the
     * previous day's first row when the pool is big enough.
     */
    fun <T> dailyOrder(items: List<T>, eventId: String, day: Long): List<T> {
        if (items.size <= 1) return items
        val rnd = java.util.Random(day * 1_000_003L + eventId.hashCode())
        val shuffled = items.toMutableList()
        java.util.Collections.shuffle(shuffled, rnd)
        // Rotate by a day-dependent row so consecutive days never start on the same films.
        val shift = ((day % 7) * 12 % shuffled.size).toInt()
        return shuffled.drop(shift) + shuffled.take(shift)
    }

    fun byId(id: String): SeasonalEvent? = all.firstOrNull { it.id == id }
    fun browseKey(event: SeasonalEvent) = "seasonal:${event.id}"
    fun fromKey(key: String): SeasonalEvent? = if (key.startsWith("seasonal:")) byId(key.removePrefix("seasonal:")) else null

    private fun dayNumber(c: Calendar): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utc.clear(); utc.set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
        return utc.timeInMillis / 86_400_000L
    }

    private fun gregorian(year: Int, month: Int, day: Int): Long {
        val c = Calendar.getInstance(zone); c.clear(); c.set(year, month - 1, day); return dayNumber(c)
    }

    /** Gregorian day number of a Hijri date (Umm al-Qura) near [gregorianYear]. */
    private fun hijri(gregorianYear: Int, hMonth: Int, hDay: Int): List<Long> = runCatching {
        val out = mutableListOf<Long>()
        val ic = android.icu.util.IslamicCalendar(android.icu.util.TimeZone.getTimeZone("Asia/Baghdad"))
        ic.calculationType = android.icu.util.IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        val probe = Calendar.getInstance(zone); probe.clear(); probe.set(gregorianYear, 0, 1)
        ic.timeInMillis = probe.timeInMillis
        val startYear = ic.get(android.icu.util.Calendar.EXTENDED_YEAR)
        for (hy in startYear - 1..startYear + 1) {
            val h = android.icu.util.IslamicCalendar(android.icu.util.TimeZone.getTimeZone("Asia/Baghdad"))
            h.calculationType = android.icu.util.IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
            h.clear()
            h.set(android.icu.util.Calendar.EXTENDED_YEAR, hy)
            h.set(android.icu.util.Calendar.MONTH, hMonth - 1)
            h.set(android.icu.util.Calendar.DAY_OF_MONTH, hDay)
            val g = Calendar.getInstance(zone); g.timeInMillis = h.timeInMillis
            out += dayNumber(g)
        }
        out
    }.getOrDefault(emptyList())

    private fun occurrences(event: SeasonalEvent, year: Int): List<Long> = when (event.id) {
        "new_year" -> listOf(gregorian(year, 1, 1), gregorian(year + 1, 1, 1))
        "christmas" -> listOf(gregorian(year, 12, 25))
        "halloween" -> listOf(gregorian(year, 10, 31))
        "valentine" -> listOf(gregorian(year, 2, 14))
        "mothers_day" -> listOf(gregorian(year, 3, 21))
        "eid_fitr" -> hijri(year, 10, 1)
        "eid_adha" -> hijri(year, 12, 10)
        else -> emptyList()
    }

    /**
     * The occasion to show today, or null. Several active at once (Christmas / New Year):
     * the nearest one still ahead wins, so «رأس السنة» takes over 5 days before 1 January.
     */
    fun active(now: Calendar = Calendar.getInstance(zone)): SeasonalEvent? {
        val today = dayNumber(now)
        val year = now.get(Calendar.YEAR)
        val hits = all.flatMap { e -> occurrences(e, year).map { e to (it - today) } }
            .filter { (_, diff) -> diff in -WINDOW_DAYS.toLong()..WINDOW_DAYS.toLong() }
        val ahead = hits.filter { it.second >= 0 }.minByOrNull { it.second }
        return (ahead ?: hits.maxByOrNull { it.second })?.first
    }
}
