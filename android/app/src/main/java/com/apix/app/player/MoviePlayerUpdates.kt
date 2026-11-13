package com.apix.app.player

import com.apix.app.ui.Home.Movies.player.ApixUnifiedPlayback
import kotlinx.coroutines.*
import java.util.function.Consumer

object MoviePlayerUpdates {
    @JvmStatic fun observe(callback: Consumer<String>): Job =
        CoroutineScope(Dispatchers.Main.immediate).launch {
            ApixUnifiedPlayback.streamUpdates.collect { json -> if (json != null) callback.accept(json) }
        }
}
