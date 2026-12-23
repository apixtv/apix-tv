package com.apix.theme.compose

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Thin, rounded "iOS-style" glyphs (runtime 1.2): drawn as hairline strokes like SF Symbols so a
 * glass player looks like the reference design instead of heavy Material shapes. Names start with
 * "ios" and are part of the icon catalogue on every platform.
 */
internal object IosIcons {
    private class Spec(val strokes: List<String>, val fills: List<String> = emptyList(), val width: Float = 1.7f, val mirror: Boolean = false)

    private val specs: Map<String, Spec> = mapOf(
        "iosBack" to Spec(listOf("M15 4.5L7.5 12l7.5 7.5"), width = 2f, mirror = true),
        "iosChevron" to Spec(listOf("M9 4.5l7.5 7.5L9 19.5"), width = 2f, mirror = true),
        "iosChevronDown" to Spec(listOf("M5 9l7 7 7-7"), width = 2f),
        "iosChevronUp" to Spec(listOf("M5 15l7-7 7 7"), width = 2f),
        "iosClose" to Spec(listOf("M6.5 6.5l11 11M17.5 6.5l-11 11"), width = 2f),
        "iosCheck" to Spec(listOf("M5 12.5l4.5 4.5L19 7.5"), width = 2.2f),
        "iosPlay" to Spec(emptyList(), listOf("M8 5.6v12.8a1 1 0 0 0 1.52 0.85l10.3-6.4a1 1 0 0 0 0-1.7L9.52 4.75A1 1 0 0 0 8 5.6z")),
        "iosPause" to Spec(emptyList(), listOf(
            "M8 5h1.6a1.4 1.4 0 0 1 1.4 1.4v11.2a1.4 1.4 0 0 1-1.4 1.4H8a1.4 1.4 0 0 1-1.4-1.4V6.4A1.4 1.4 0 0 1 8 5z",
            "M14.4 5H16a1.4 1.4 0 0 1 1.4 1.4v11.2A1.4 1.4 0 0 1 16 19h-1.6a1.4 1.4 0 0 1-1.4-1.4V6.4A1.4 1.4 0 0 1 14.4 5z")),
        "iosReplay10" to Spec(listOf(
            "M12 3.8A8.2 8.2 0 1 1 3.8 12", "M14.2 1.6L12 3.8l2.2 2.2",
            "M8.6 10.1l1.3-0.9v6", "M14 9.2a1.75 2.9 0 0 1 0 5.8a1.75 2.9 0 0 1 0-5.8z"), width = 1.5f),
        "iosForward10" to Spec(listOf(
            "M12 3.8A8.2 8.2 0 1 0 20.2 12", "M9.8 1.6L12 3.8 9.8 6",
            "M8.6 10.1l1.3-0.9v6", "M14 9.2a1.75 2.9 0 0 1 0 5.8a1.75 2.9 0 0 1 0-5.8z"), width = 1.5f),
        "iosSubtitles" to Spec(listOf(
            "M5 4.5h14A2 2 0 0 1 21 6.5v8.5a2 2 0 0 1-2 2h-7.5L7 20.5V17H5a2 2 0 0 1-2-2V6.5a2 2 0 0 1 2-2z",
            "M7 9.5h4.5M13.5 9.5H17M7 12.8h7M16.2 12.8H17")),
        "iosAudio" to Spec(listOf("M9.5 17.5V6.2l10-2.2v11.3", "M9.5 17.5a2.6 2.6 0 1 1-5.2 0a2.6 2.6 0 1 1 5.2 0z",
            "M19.5 15.3a2.6 2.6 0 1 1-5.2 0a2.6 2.6 0 1 1 5.2 0z")),
        "iosSpeed" to Spec(listOf("M4.2 17.2a8.4 8.4 0 1 1 15.6 0", "M12 14.2l3.8-4.6", "M12 5.6v1.4M6.4 8.3l1 1M17.6 8.3l-1 1"),
            listOf("M13.4 14.2a1.4 1.4 0 1 1-2.8 0a1.4 1.4 0 1 1 2.8 0z")),
        "iosFullscreen" to Spec(listOf("M4 9V6a2 2 0 0 1 2-2h3", "M15 4h3a2 2 0 0 1 2 2v3", "M20 15v3a2 2 0 0 1-2 2h-3", "M9 20H6a2 2 0 0 1-2-2v-3")),
        "iosExitFullscreen" to Spec(listOf("M9 4v3a2 2 0 0 1-2 2H4", "M20 9h-3a2 2 0 0 1-2-2V4", "M15 20v-3a2 2 0 0 1 2-2h3", "M4 15h3a2 2 0 0 1 2 2v3")),
        "iosEpisodes" to Spec(listOf("M5 7.5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z", "M8.5 3.5L12 7l3.5-3.5")),
        "iosStack" to Spec(listOf("M5.5 9h13a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5v-8A1.5 1.5 0 0 1 5.5 9z", "M6.5 6h11", "M8.5 3.5h7")),
        "iosMore" to Spec(emptyList(), listOf("M7.6 12a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0z", "M13.6 12a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0z",
            "M19.6 12a1.6 1.6 0 1 1-3.2 0a1.6 1.6 0 1 1 3.2 0z")),
        "iosQuality" to Spec(listOf("M4 7.5h8.5M17.5 7.5H20M4 16.5h2.5M11.5 16.5H20", "M17 7.5a2.3 2.3 0 1 1-4.6 0a2.3 2.3 0 1 1 4.6 0z",
            "M11.3 16.5a2.3 2.3 0 1 1-4.6 0a2.3 2.3 0 1 1 4.6 0z")),
        "iosServer" to Spec(listOf("M5.5 4h13A1.5 1.5 0 0 1 20 5.5v3A1.5 1.5 0 0 1 18.5 10h-13A1.5 1.5 0 0 1 4 8.5v-3A1.5 1.5 0 0 1 5.5 4z",
            "M5.5 14h13a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5v-3A1.5 1.5 0 0 1 5.5 14z", "M7.5 7h1.5M7.5 17h1.5")),
        "iosAspect" to Spec(listOf("M5 5.5h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2z", "M7 11V8.5h3M17 13v2.5h-3")),
        "iosLock" to Spec(listOf("M6.5 10.5h11a1.5 1.5 0 0 1 1.5 1.5v6.5a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 18.5V12a1.5 1.5 0 0 1 1.5-1.5z", "M8 10.5V7.5a4 4 0 0 1 8 0v3")),
        "iosPip" to Spec(listOf("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z"),
            listOf("M13 12h5a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z")),
        "iosSettings" to Spec(listOf("M12 8.6a3.4 3.4 0 1 1 0 6.8a3.4 3.4 0 1 1 0-6.8z",
            "M12 2.8l1.6 2.4 2.8-0.6 0.6 2.8 2.4 1.6-1.3 2.5 1.3 2.5-2.4 1.6-0.6 2.8-2.8-0.6L12 21.2l-1.6-2.4-2.8 0.6-0.6-2.8-2.4-1.6L5.9 12 4.6 9.5 7 7.9l0.6-2.8 2.8 0.6z")),
        "iosHome" to Spec(listOf("M4 10.5L12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-5V20H5a1 1 0 0 1-1-1z")),
        "iosMovie" to Spec(listOf("M5 4.5h14a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5z",
            "M7.5 4.5v15M16.5 4.5v15M3.5 9h4M3.5 15h4M16.5 9h4M16.5 15h4")),
        "iosTv" to Spec(listOf("M4.5 5h15A1.5 1.5 0 0 1 21 6.5v9a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 15.5v-9A1.5 1.5 0 0 1 4.5 5z", "M8 20.5h8")),
        "iosLive" to Spec(listOf("M7.8 7.8a6 6 0 0 0 0 8.4M16.2 7.8a6 6 0 0 1 0 8.4M5 5a10 10 0 0 0 0 14M19 5a10 10 0 0 1 0 14"),
            listOf("M13.8 12a1.8 1.8 0 1 1-3.6 0a1.8 1.8 0 1 1 3.6 0z")),
        "iosHeart" to Spec(listOf("M12 20s-7.5-4.6-7.5-10.2A4.3 4.3 0 0 1 12 7.2a4.3 4.3 0 0 1 7.5 2.6C19.5 15.4 12 20 12 20z")),
        "iosSearch" to Spec(listOf("M17.5 10.5a7 7 0 1 1-14 0a7 7 0 1 1 14 0z", "M15.6 15.6L20.5 20.5"), width = 2f),
        "iosPerson" to Spec(listOf("M15.8 7.8a3.8 3.8 0 1 1-7.6 0a3.8 3.8 0 1 1 7.6 0z", "M4.5 20.5a7.5 7.5 0 0 1 15 0")),
        "iosBell" to Spec(listOf("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15z", "M10 20.5a2 2 0 0 0 4 0")),
        "iosDownload" to Spec(listOf("M12 4v11M7.5 10.8L12 15.3l4.5-4.5", "M5 19.5h14")),
        "iosHistory" to Spec(listOf("M4.5 12a7.5 7.5 0 1 0 2.2-5.3", "M4.2 4.2v3.6h3.6", "M12 8v4.5l3 2")),
        "iosRefresh" to Spec(listOf("M19.5 12a7.5 7.5 0 1 1-2.2-5.3", "M19.8 4.2v3.6h-3.6")),
        "iosInfo" to Spec(listOf("M20.5 12a8.5 8.5 0 1 1-17 0a8.5 8.5 0 1 1 17 0z", "M12 11v5.5"), listOf("M13 7.8a1 1 0 1 1-2 0a1 1 0 1 1 2 0z")),
        "iosLogout" to Spec(listOf("M14 4.5H6.5a1.5 1.5 0 0 0-1.5 1.5v12a1.5 1.5 0 0 0 1.5 1.5H14", "M10.5 12h10M17 8.5l3.5 3.5-3.5 3.5"), mirror = true),
        "iosGrid" to Spec(listOf("M5 4h4.5a1 1 0 0 1 1 1v4.5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
            "M14.5 4H19a1 1 0 0 1 1 1v4.5a1 1 0 0 1-1 1h-4.5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
            "M5 13.5h4.5a1 1 0 0 1 1 1V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4.5a1 1 0 0 1 1-1z",
            "M14.5 13.5H19a1 1 0 0 1 1 1V19a1 1 0 0 1-1 1h-4.5a1 1 0 0 1-1-1v-4.5a1 1 0 0 1 1-1z")),
    )

    val NAMES: Set<String> get() = specs.keys

    private val cache = HashMap<String, ImageVector>()

    fun of(name: String): ImageVector? {
        cache[name]?.let { return it }
        val s = specs[name] ?: return null
        val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f, autoMirror = s.mirror)
        for (d in s.strokes) b.addPath(
            pathData = PathParser().parsePathString(d).toNodes(), fill = null, stroke = SolidColor(Color.Black),
            strokeLineWidth = s.width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
        for (d in s.fills) b.addPath(pathData = PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black))
        return b.build().also { cache[name] = it }
    }
}
