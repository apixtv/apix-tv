package com.apix.app.player.subtitles

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.delay

/**
 * External subtitles drawn next to the player instead of inside it.
 *
 * Before, choosing an external subtitle rebuilt the player's media source (video + subtitle
 * sidecar), so the video stopped and buffered again as if the connection had dropped. Now the
 * file is parsed once and its lines are shown on top of the video from the player's position:
 * the video never stops, and the timing offset applies instantly.
 */
object ExternalSubtitleCues {
    data class Line(val startMs: Long, val endMs: Long, val text: String)

    private val TIME = Regex("""(?:(\d{1,2}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")

    private fun ms(m: MatchResult): Long {
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLong()
        val s = m.groupValues[3].toLong()
        val frac = m.groupValues[4].padEnd(3, '0').take(3).toLong()
        return ((h * 60 + min) * 60 + s) * 1000 + frac
    }

    private fun clean(text: String): String = text
        .replace(Regex("""\{[^}]*\}"""), "")      // {\an8}, {\i1} …
        .replace(Regex("""<[^>]+>"""), "")        // <i>, <font …>, <c.yellow> …
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&nbsp;", " ").replace("&lrm;", "").replace("&rlm;", "")
        .replace("\\N", "\n")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** SRT and WebVTT. Returns an empty list for anything else (the caller then falls back). */
    fun parse(content: String): List<Line> {
        val text = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val out = ArrayList<Line>()
        for (block in text.split(Regex("""\n[ \t]*\n+"""))) {
            val rows = block.split('\n')
            val timeRow = rows.indexOfFirst { it.contains("-->") }
            if (timeRow < 0) continue
            val parts = rows[timeRow].split("-->")
            if (parts.size < 2) continue
            val start = TIME.find(parts[0])?.let(::ms) ?: continue
            val end = TIME.find(parts[1])?.let(::ms) ?: continue
            if (end <= start) continue
            val body = clean(rows.drop(timeRow + 1).joinToString("\n"))
            if (body.isNotEmpty()) out += Line(start, end, body)
        }
        out.sortBy { it.startMs }
        return out
    }

    /** Lines on screen at [positionMs] (overlapping lines are all shown). */
    fun activeAt(lines: List<Line>, positionMs: Long): List<Line> {
        if (lines.isEmpty()) return emptyList()
        var lo = 0; var hi = lines.size - 1; var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) { last = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (last < 0) return emptyList()
        val result = ArrayList<Line>(2)
        var i = last
        // look back a little for long lines that started earlier and are still on screen
        while (i >= 0 && last - i < 8) {
            val l = lines[i]
            if (positionMs < l.endMs) result.add(0, l)
            i--
        }
        return result
    }
}

/**
 * Draws [lines] over the video, following [player]'s position. [delayMs] > 0 shows the
 * subtitles later, < 0 earlier (same meaning as the old shifted-file delay).
 */
@SuppressLint("UnsafeOptInUsageError")
@Composable
fun ExternalSubtitleLayer(
    player: Player,
    lines: List<ExternalSubtitleCues.Line>,
    delayMs: Int,
    appearance: SubtitleAppearance,
    modifier: Modifier = Modifier,
) {
    val viewRef = remember { mutableStateOf<SubtitleView?>(null) }
    AndroidView(
        factory = { ctx -> SubtitleView(ctx).also { appearance.apply(it); viewRef.value = it } },
        update = { appearance.apply(it) },
        modifier = modifier,
    )
    LaunchedEffect(lines, delayMs) {
        var shown: List<ExternalSubtitleCues.Line>? = null
        while (true) {
            val view = viewRef.value
            if (view != null) {
                val active = ExternalSubtitleCues.activeAt(lines, player.currentPosition - delayMs)
                if (active != shown) {
                    shown = active
                    view.setCues(active.map { Cue.Builder().setText(it.text).build() })
                }
            }
            delay(50)
        }
    }
}
