package com.apix.app.ui.Home.Movies.data.anime

import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/**
 * Pure helpers that map a TMDB anime episode (season + episode) to the right AniList entry
 * and the episode number inside that entry. Nothing here is stored or cached.
 *
 * TMDB often keeps a franchise in one long season (One Piece, Solo Leveling S1 with 25
 * episodes) while AniList splits it into arcs/cours/sequels. So the mapper:
 *  1. converts the TMDB position into an absolute episode number,
 *  2. picks the best AniList candidate by title, year, format, rating and story overlap,
 *  3. walks back to the franchise root through PREQUEL links and forward through SEQUEL
 *     links, counting only TV/TV_SHORT/ONA episodes, until the absolute episode fits.
 */
object AnimeEpisodeMapper {

    data class TmdbSeason(val number: Int, val episodeCount: Int)

    data class TmdbHints(
        val titles: List<String>,
        val year: Int = 0,
        val overview: String = "",
        /** TMDB vote_average on 0..10. */
        val rating: Double = 0.0,
        val isMovie: Boolean = false,
    )

    private val SERIES_FORMATS = setOf("TV", "TV_SHORT", "ONA")

    /**
     * Absolute episode number for a TMDB season/episode. When the episode number is already
     * larger than the season's own episode count, TMDB is using absolute numbering.
     */
    fun absoluteEpisode(seasons: List<TmdbSeason>, seasonNumber: Int, episodeNumber: Int): Int {
        val regular = seasons.filter { it.number >= 1 && it.episodeCount > 0 }.sortedBy { it.number }
        if (regular.isEmpty() || seasonNumber <= 1) return episodeNumber
        val current = regular.firstOrNull { it.number == seasonNumber }
        if (current != null && episodeNumber > current.episodeCount) return episodeNumber
        val before = regular.filter { it.number < seasonNumber }.sumOf { it.episodeCount }
        return before + episodeNumber
    }

    // ------------------------------------------------------------------ scoring

    fun normalizeTitle(raw: String): String = raw.lowercase(Locale.ROOT)
        .replace(Regex("""[\p{Punct}’“”«»・：！？－]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun tokens(raw: String, min: Int = 1): Set<String> =
        normalizeTitle(raw).split(' ').filter { it.length >= min }.toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        return inter / (a.size + b.size - inter)
    }

    fun titleSimilarity(a: String, b: String): Double {
        val x = normalizeTitle(a)
        val y = normalizeTitle(b)
        if (x.isBlank() || y.isBlank()) return 0.0
        if (x == y) return 1.0
        if (x.startsWith(y) || y.startsWith(x)) return 0.8
        if (x.contains(y) || y.contains(x)) return 0.65
        return jaccard(tokens(x), tokens(y)) * 0.6
    }

    fun mediaTitles(m: JSONObject): List<String> {
        val t = m.optJSONObject("title")
        val out = mutableListOf<String>()
        listOf("english", "romaji", "native").forEach { k ->
            t?.optString(k)?.takeIf { it.isNotBlank() && it != "null" }?.let(out::add)
        }
        m.optJSONArray("synonyms")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out
    }

    fun score(m: JSONObject, hints: TmdbHints): Double {
        val titles = mediaTitles(m)
        val titleScore = hints.titles.maxOfOrNull { q -> titles.maxOfOrNull { titleSimilarity(q, it) } ?: 0.0 } ?: 0.0
        var s = titleScore * 2.0

        val fmt = m.optString("format")
        s += when {
            hints.isMovie && fmt == "MOVIE" -> 0.6
            hints.isMovie -> -0.6
            fmt in SERIES_FORMATS -> 0.3
            fmt == "MOVIE" -> -0.8
            else -> -0.2 // OVA / SPECIAL / MUSIC
        }

        val year = m.optJSONObject("startDate")?.optInt("year", 0) ?: 0
        if (hints.year > 0 && year > 0) {
            s += when (abs(year - hints.year)) {
                0 -> 0.4
                1 -> 0.25
                in 2..3 -> 0.0
                else -> -0.4
            }
        }

        val avg = m.optInt("averageScore", 0)
        if (hints.rating > 0 && avg > 0) {
            val diff = abs(hints.rating * 10 - avg)
            s += 0.15 * (1.0 - (diff / 40.0).coerceAtMost(1.0))
        }

        val desc = m.optString("description").replace(Regex("<[^>]+>"), " ")
        if (hints.overview.isNotBlank() && desc.isNotBlank()) {
            s += 0.5 * jaccard(tokens(hints.overview, 4), tokens(desc, 4))
        }
        return s
    }

    fun best(candidates: Collection<JSONObject>, hints: TmdbHints): JSONObject? =
        candidates.map { it to score(it, hints) }
            .filter { it.second >= 1.0 } // needs a real title match, not only year/format
            .maxByOrNull { it.second }?.first

    // ----------------------------------------------------------- franchise walk

    private fun relation(m: JSONObject, type: String): List<JSONObject> {
        val edges = m.optJSONObject("relations")?.optJSONArray("edges") ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until edges.length()) {
            val e = edges.optJSONObject(i) ?: continue
            if (e.optString("relationType") != type) continue
            val node = e.optJSONObject("node") ?: continue
            if (node.optString("type", "ANIME") != "ANIME") continue
            out += node
        }
        return out.sortedWith(compareBy<JSONObject> { it.optJSONObject("startDate")?.optInt("year", 9999) ?: 9999 }
            .thenBy { it.optJSONObject("startDate")?.optInt("month", 99) ?: 99 })
    }

    /**
     * Whether an entry is part of the counted TV story. A short ONA/special prequel such as
     * One Piece's 1-episode ONA must never shift the episode count; a real ONA season counts.
     */
    fun isStory(node: JSONObject, rootFormat: String): Boolean = when (node.optString("format")) {
        "TV", "TV_SHORT" -> true
        "ONA" -> rootFormat == "ONA" || node.optInt("episodes", 0) >= 6
        else -> false
    }

    /** Next node of the main story: prefer a counted sequel, else step through a movie. */
    private fun nextStory(nodes: List<JSONObject>, rootFormat: String): JSONObject? =
        nodes.firstOrNull { isStory(it, rootFormat) }
            ?: nodes.firstOrNull { it.optString("format") == "MOVIE" }

    /**
     * Walks the franchise and returns (aniListId, episodeInEntry). [fetch] loads a Media with
     * its relations by id (live request, no cache). Returns null when the chain cannot place
     * the episode, so the caller can fall back.
     */
    suspend fun mapAbsolute(
        start: JSONObject,
        absolute: Int,
        maxHops: Int = 14,
        fetch: suspend (Int) -> JSONObject?,
    ): Pair<Int, Int>? {
        // 1) back to the root of the TV story
        var root = start
        val startFormat = start.optString("format")
        var hops = 0
        val visited = HashSet<Int>()
        visited += root.optInt("id")
        while (hops++ < maxHops) {
            // Only a counted TV-story prequel moves the root back (never a movie/ONA special).
            val prev = relation(root, "PREQUEL").reversed().firstOrNull { isStory(it, startFormat) } ?: break
            val full = fetch(prev.optInt("id")) ?: break
            if (!visited.add(full.optInt("id"))) break
            root = full
        }
        // a movie root would shift every count: move forward to the first TV-like entry
        while (!isStory(root, startFormat) && hops++ < maxHops) {
            val nxt = nextStory(relation(root, "SEQUEL"), startFormat) ?: break
            root = fetch(nxt.optInt("id")) ?: break
        }

        // 2) forward, counting episodes
        var offset = 0
        var node: JSONObject? = root
        visited.clear()
        var lastCounted: JSONObject? = null
        var lastOffset = 0
        hops = 0
        val rootFormat = root.optString("format")
        while (node != null && hops++ < maxHops) {
            if (!visited.add(node.optInt("id"))) break
            if (isStory(node, rootFormat)) {
                val eps = node.optInt("episodes", 0)
                val open = eps <= 0 // ongoing / unknown length absorbs the remainder
                if (open || absolute <= offset + eps) {
                    return node.optInt("id") to (absolute - offset).coerceAtLeast(1)
                }
                lastCounted = node
                lastOffset = offset
                offset += eps
            }
            val nxt = nextStory(relation(node, "SEQUEL"), rootFormat) ?: break
            node = fetch(nxt.optInt("id"))
        }
        // Past the last known entry (new cour not linked yet): stay on the last entry.
        return lastCounted?.let { it.optInt("id") to (absolute - lastOffset).coerceAtLeast(1) }
    }
}
