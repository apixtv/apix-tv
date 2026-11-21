package com.apix.app.ui.Home.Movies.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VegaProviderManifestTest {
    @Test
    fun parsesUpstreamArrayAndExcludesDisabledEntries() {
        val json = """
            [
              {"display_name":"4khdHub","value":"4khdhub","version":"2.21","type":"global","disabled":false},
              {"display_name":"Disabled","value":"disabledSource","version":"1.0","type":"global","disabled":true}
            ]
        """.trimIndent()

        val result = VegaProviderManifest.parse(json, "https://raw.githubusercontent.com/example/providers/main")

        assertEquals(1, result.size)
        assertEquals("4khdhub", result.single().id)
        assertTrue("stream" in result.single().requiredModules)
        assertTrue("settings" in result.single().optionalModules)
    }

    @Test
    fun buildsPublishedDistModuleUrl() {
        val descriptor = VegaProviderDescriptor(
            id = "example", displayName = "Example", version = "1.0",
            icon = null, region = "global", hasSettings = false,
            requiredModules = setOf("catalog", "posts", "meta", "stream"),
            optionalModules = setOf("episodes", "settings"),
        )

        assertEquals(
            "https://raw.githubusercontent.com/example/providers/main/dist/example/stream.js",
            descriptor.moduleUrl("https://raw.githubusercontent.com/example/providers/main/", "stream"),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsafeProviderIdentifiers() {
        VegaProviderManifest.parse(
            """[{"display_name":"Bad","value":"../bad","version":"1","type":"global"}]""",
            "https://raw.githubusercontent.com/example/providers/main",
        )
    }
}
