package com.lagradost.cloudstream3.actions

import com.lagradost.cloudstream3.utils.Coroutines.atomicListOf
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.UiText

/**
 * APiX: playback goes through the unified PlayerActivity, so this only keeps
 * the registry plugins use when they call registerVideoClickAction().
 */
object VideoClickActionHolder {
    val allVideoClickActions = atomicListOf<VideoClickAction>()

    fun getByUniqueId(uniqueId: String): VideoClickAction? =
        allVideoClickActions.firstOrNull { it.uniqueId() == uniqueId }
}

abstract class VideoClickAction {
    abstract val name: UiText
    open val oneSource: Boolean = false
    open val isPlayer: Boolean = false
    open val sourceTypes: Set<ExtractorLinkType> = ExtractorLinkType.entries.toSet()
    var sourcePlugin: String? = null

    fun uniqueId(): String = "$sourcePlugin:${this::class.java.name}"
}
