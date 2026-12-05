@file:Suppress("unused", "UNUSED_PARAMETER")
package com.apix.app.iptv

import android.content.Context

/** IPTV (Xtream) accounts are an Android-only feature; on desktop they are never active. */
object IptvAccount {
    @JvmStatic fun isActive(context: Context?): Boolean = false
}
object IptvVodMatcher {
    @JvmStatic fun resolve(context: Context?, vararg args: Any?): List<Any> = emptyList()
}
