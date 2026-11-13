package com.apix.app.player

import java.util.Locale

object PlayerSelection {
    @JvmStatic fun useActivity(value: String?): Boolean =
        value?.trim()?.lowercase(Locale.ROOT) in setOf("engine2", "player_activity")
}
