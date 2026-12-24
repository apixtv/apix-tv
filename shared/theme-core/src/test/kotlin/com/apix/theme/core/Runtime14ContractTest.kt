package com.apix.theme.core

import org.junit.Assert.*
import org.junit.Test

/** Runtime 1.4.0: the resume prompt «المزيد» actions and the themes button contract. */
class Runtime14ContractTest {
    @Test fun runtimeIs140() = assertEquals("1.4.0", THEME_RUNTIME_VERSION)

    @Test fun resumeMoreActionsAreScopedToResumePrompt() {
        for (id in listOf("resume.openMore", "resume.openDetails", "resume.openServers", "resume.exit")) {
            val spec = ThemeActions.all[id]
            assertNotNull("missing $id", spec)
            assertEquals(setOf("player.resume"), spec!!.screens)
        }
    }

    @Test fun openThemesStillRegistered() = assertNotNull(ThemeActions.all["app.openThemes"])
}
