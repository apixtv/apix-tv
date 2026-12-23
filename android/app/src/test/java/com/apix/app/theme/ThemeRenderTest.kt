package com.apix.app.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.apix.theme.compose.ThemeActionHost
import com.apix.theme.compose.ThemeScreenView
import com.apix.theme.core.*
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders every bundled theme on real Android Compose (Robolectric) for phone portrait,
 * phone landscape and TV, on the home and the player overlay. A theme that throws while
 * composing, measuring or drawing fails here instead of crashing the app on a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeRenderTest {
    @get:Rule val rule = createComposeRule()

    private fun dist(): File {
        var d: File? = File("").absoluteFile
        while (d != null) { val f = File(d, "themes/dist"); if (f.isDirectory) return f; d = d.parentFile }
        error("themes/dist not found")
    }

    private val playerData = ThemeDataScope { p ->
        when (p) {
            "player.title" -> "Dune: Part Two"; "player.subtitle" -> "S1 · E3"
            "player.position" -> 754_000L; "player.duration" -> 9_960_000L; "player.buffered" -> 1_200_000L
            "player.isPlaying" -> true; "player.isBuffering" -> false; "player.isLive" -> false
            "player.controlsVisible" -> true; "player.speed" -> 1f; "player.error" -> null
            "home.time" -> "21:40"; "home.date" -> "الثلاثاء"; "home.hasUnread" -> true; "home.unreadNotifications" -> 2
            else -> null
        }
    }
    private val host = object : ThemeActionHost {
        override fun isAvailable(actionId: String) = true
        override fun invoke(actionId: String, args: Map<String, Any?>) {}
    }

    @Test fun allThemesRenderEverywhere() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val zips = dist().listFiles { f -> f.name.endsWith(".zip") }!!.sortedBy { it.name }
        assertTrue(zips.isNotEmpty())
        val cases = mutableListOf<Triple<ThemePackage, String, ThemeEnvironment>>()
        for (z in zips) {
            val repo = ThemeRepository(File(ctx.filesDir, "t-${z.nameWithoutExtension}"), ThemePlatform.ANDROID,
                { setOf("input.touch", "input.remote", "player.pip", "player.hdrLayer") }, ThemeIntegrity.TrustStore(emptyMap(), true))
            val r = repo.importZip(z)
            assertTrue("${z.name}: $r", r is ThemeImportResult.Installed)
            val pkg = repo.load((r as ThemeImportResult.Installed).theme.themeId)!!
            for ((form, w, h) in listOf(Triple("phone", 393, 764), Triple("phone", 764, 393), Triple("tv", 960, 540)))
                for (s in pkg.screens.keys)
                    cases += Triple(pkg, s, ThemeEnvironment(ThemePlatform.ANDROID, form, w, h, true, false, form == "tv",
                        setOf("input.touch", "input.remote", "player.pip", "player.hdrLayer")))
        }
        var idx by androidx.compose.runtime.mutableStateOf(0)
        rule.setContent {
            val (pkg, screen, env) = cases[idx]
            Box(Modifier.size(env.widthDp.dp, env.heightDp.dp)) {
                ThemeScreenView(pkg, screen, env, playerData, host, AndroidThemeEngine.services,
                    { src -> File(pkg.rootDir, src.removePrefix("asset://")).takeIf { it.isFile } })
            }
        }
        for (i in cases.indices) {
            rule.runOnIdle { idx = i }
            rule.waitForIdle()
            println("rendered ${cases[i].first.manifest.themeId} ${cases[i].second} ${cases[i].third.formFactor} ${cases[i].third.widthDp}x${cases[i].third.heightDp}")
        }
    }
}
