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

    /** Gregorian day numbers of a Hijri date (Umm al-Qura, java.time) near [gregorianYear]. */
    private fun hijri(gregorianYear: Int, hMonth: Int, hDay: Int): List<Long> = runCatching {
        val startYear = java.time.chrono.HijrahDate.from(java.time.LocalDate.of(gregorianYear, 1, 1))
            .get(java.time.temporal.ChronoField.YEAR)
        (startYear - 1..startYear + 1).mapNotNull { hy ->
            runCatching { java.time.LocalDate.from(java.time.chrono.HijrahDate.of(hy, hMonth, hDay)).toEpochDay() }.getOrNull()
        }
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
