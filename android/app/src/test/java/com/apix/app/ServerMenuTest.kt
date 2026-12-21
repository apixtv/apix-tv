package com.apix.app

import com.apix.app.data.FallbackServer
import com.apix.app.data.VideoQuality
import com.apix.app.player.ServerMenu
import com.apix.app.ui.Home.Movies.data.ApixCreators
import com.apix.app.ui.Home.Movies.data.SeasonalEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerMenuTest {
    private fun srv(name: String, group: String?, vararg q: Int) = FallbackServer(
        name = name, url = "https://x/$name", group = group,
        qualities = q.map { VideoQuality(name = "${it}p", url = "https://x/$name/$it", quality = it) },
    )

    @Test fun groupsByMainSourceInNumberOrder() {
        val list = listOf(
            srv("CinemaOS 1", "مصدر رئيسي 4", 1080, 720),
            srv("Vidy", "مصدر رئيسي 1", 0, 1080, 720),
            srv("VixSrc", "مصدر رئيسي 2", 1080),
        )
        val rows = ServerMenu.rows(list).map { (it as ServerMenu.Row.Group).name }
        assertEquals(listOf("مصدر رئيسي 1", "مصدر رئيسي 2", "مصدر رئيسي 4"), rows)
    }

    @Test fun serversInsideASourceKeepPullOrder() {
        val list = listOf(
            srv("a", "مصدر رئيسي 1", 0),
            srv("b", "مصدر رئيسي 1", 720),
            srv("c", "مصدر رئيسي 1", 1080, 720),
            srv("d", "مصدر رئيسي 1", 1080),
            srv("e", "مصدر رئيسي 1", 1080),
        )
        val labels = ServerMenu.entries(list, list.indices.toList()).map { it.index to it.label }
        assertEquals(listOf(0 to "سيرفر متعدد 1", 2 to "سيرفر متعدد 2", 3 to "سيرفر 1080", 4 to "سيرفر 1080 (2)", 1 to "سيرفر 720"), labels)
    }

    @Test fun listsWithoutGroupsStayFlat() {
        val list = listOf(srv("live 1", null, 0), srv("live 2", null, 0))
        assertTrue(!ServerMenu.hasGroups(list))
        assertEquals(2, ServerMenu.rows(list).count { it is ServerMenu.Row.Single })
    }

    @Test fun occasionOrderChangesEveryDayAndIsStableWithinADay() {
        val films = (1..60).toList()
        val today = SeasonalEvents.dailyOrder(films, "christmas", 20_000)
        assertEquals(today, SeasonalEvents.dailyOrder(films, "christmas", 20_000))
        assertNotEquals(today.take(12), SeasonalEvents.dailyOrder(films, "christmas", 20_001).take(12))
        assertEquals(films.toSet(), today.toSet())
    }

    @Test fun nolanIsTheFirstCreator() {
        assertEquals("christopher-nolan", ApixCreators.all.first().slug)
        assertEquals(ApixCreators.all.size, ApixCreators.all.map { it.slug }.toSet().size)
    }
}
