package com.lagradost.cloudstream3.utils

import android.content.Context
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.StringRes

/**
 * APiX compatibility layer: tiny standalone replacements for the parts of the
 * full CloudStream app that the plugin engine still needs.
 */
sealed class UiText {
    data class DynamicString(val value: String) : UiText()
    class StringResource(@StringRes val resId: Int, val args: List<Any> = emptyList()) : UiText()

    fun asStringNull(context: Context?): String? = context?.let { asString(it) }

    fun asString(context: Context): String = when (this) {
        is DynamicString -> value
        is StringResource -> if (args.isEmpty()) context.getString(resId)
        else context.getString(resId, *args.toTypedArray())
    }

    override fun toString(): String = when (this) {
        is DynamicString -> value
        is StringResource -> "res:$resId"
    }
}

fun txt(value: String): UiText = UiText.DynamicString(value)
fun txt(@StringRes resId: Int, vararg args: Any): UiText = UiText.StringResource(resId, args.toList())

/** Fired when plugins finish loading (true = force reload). */
val afterPluginsLoadedEvent = Event<Boolean>()

/** Last fatal error recorded; non-null triggers plugin safe mode. */
var lastError: String? = null

fun Context.colorFromAttribute(@AttrRes attr: Int): Int {
    val tv = TypedValue()
    theme.resolveAttribute(attr, tv, true)
    return tv.data
}

fun sanitizeFilename(name: String, removeSpaces: Boolean = false): String {
    val reserved = "|\\?*<\":>+[]/'"
    var out = name
    for (c in reserved) out = out.replace(c, ' ')
    if (removeSpaces) out = out.replace(" ", "")
    return out.replace("  ", " ").trim()
}
