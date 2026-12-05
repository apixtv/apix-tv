package com.apix.app.vip

import android.content.Context

/** VIP expiry cached at gate time (Windows stores it in the same gate_prefs file). */
class VipCache(private val context: Context) {
    private val prefs get() = context.getSharedPreferences("vip_cache", Context.MODE_PRIVATE)
    fun expiresAt(): Long = prefs.getLong("expires_at", 0L)
    fun save(expiresAt: Long) { prefs.edit().putLong("expires_at", expiresAt).apply() }
    fun clear() { prefs.edit().clear().apply() }
}
