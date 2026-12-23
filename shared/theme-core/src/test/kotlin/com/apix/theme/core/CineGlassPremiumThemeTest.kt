package com.apix.theme.core

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The full-app CineGlass Premium package: one ZIP that themes every Android screen. */
class CineGlassPremiumThemeTest {
    private fun distDir(): File {
        var d: File? = File("").absoluteFile
        while (d != null) { val f = File(d, "themes/dist"); if (f.isDirectory) return f; d = d.parentFile }
        error("themes/dist not found")
    }
    private fun load(): ThemePackage {
        val root = kotlin.io.path.createTempDirectory("cgp-test").toFile()
        val repo = ThemeRepository(root, ThemePlatform.ANDROID, { setOf("player.pip", "player.hdrLayer") }, ThemeIntegrity.TrustStore(emptyMap(), true))
        val res = repo.importZip(File(distDir(), "cineglass-premium.zip"))
        assertTrue("import: $res", res is ThemeImportResult.Installed)
        return repo.load("tv.apix.cineglass-premium")!!
    }
    private fun all(n: ThemeNode): List<ThemeNode> = listOf(n) + n.children.flatMap { all(it) }
    private fun click(n: ThemeNode) = n.on["click"]?.action

    @Test fun coversEveryScreenFromOneZip() {
        assertEquals(setOf("app.home", "player.native", "movies.home", "movies.section", "media.detail", "media.search",
            "favorites", "live.main", "live.subchannels", "settings", "app.settings"), load().screens.keys)
    }

    @Test fun playerKeepsExtraButtonsInsideMoreAndTimelineOnTheLeft() {
        val player = load().screens.getValue("player.native")
        for (root in listOf(player.root) + player.variants.map { it.second }) {
            val ext = all(root).mapNotNull { click(it) }.toSet()
            val top = all(root).first { it.id.startsWith("top") && it.type == "row" }
            // Only "back" on the top bar; servers / channels in the ⋯ sheet, episodes on the bar (runtime 1.2).
            assertEquals(listOf("player.back"), all(top).mapNotNull { click(it) })
            val more = all(root).first { it.type == "sheet" && it.id.startsWith("moreSheet") }
            val inMore = all(more).mapNotNull { click(it) }.toSet()
            assertTrue(inMore.containsAll(setOf("player.openFallbackServers", "player.openChannels")))
            assertFalse("player.openEpisodes" in inMore)
            val bottom = all(root).first { it.id.startsWith("bottom") }
            assertEquals("ltr", bottom.props["layoutDirection"])
            assertEquals("timeline", all(bottom.children.first()).first { it.type == "timeline" }.type)
            val centre = all(root).first { it.id.startsWith("center") }
            assertEquals("ltr", centre.props["layoutDirection"])
            assertEquals(-10000, (all(centre).first { click(it) == "player.seekBy" }.on["click"]!!.args["ms"] as Number).toInt())
            // Everything outside the ⋯ sheet is the essential set only.
            assertTrue((ext - inMore).all { it in setOf("player.back", "player.playPause", "player.seekBy", "player.openSubtitles", "player.openTrackSelection", "player.setResizeMode", "player.retry", "player.openEpisodes") })
        }
    }
}
