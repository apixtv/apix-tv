package com.apix.app.notification

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SmartNotification(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val type: String = "system", // "expiry", "new_episode", "system"
    val actionText: String = "",
    val actionUrl: String = "",
    val targetItemId: String = "",
    var isRead: Boolean = false,
)

object SmartNotificationManager {
    private const val TAG = "SmartNotificationMgr"
    private const val PREFS = "apix_smart_notifications"
    private const val KEY_ITEMS = "notification_items"
    private const val KEY_NOTIFY_EPISODES = "notify_episodes"
    private const val KEY_NOTIFY_EXPIRY = "notify_expiry"
    private const val KEY_LAST_EXPIRY_ALERT_DATE = "last_expiry_alert_date"

    private fun sp(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun getNotifications(context: Context): List<SmartNotification> {
        val raw = sp(context).getString(KEY_ITEMS, null) ?: return emptyList()
        val list = mutableListOf<SmartNotification>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SmartNotification(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        message = obj.optString("message"),
                        timestamp = obj.optLong("timestamp"),
                        type = obj.optString("type"),
                        actionText = obj.optString("actionText"),
                        actionUrl = obj.optString("actionUrl"),
                        targetItemId = obj.optString("targetItemId"),
                        isRead = obj.optBoolean("isRead", false),
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing notifications", e)
        }
        return list.sortedByDescending { it.timestamp }
    }

    @Synchronized
    fun addNotification(context: Context, notification: SmartNotification) {
        val current = getNotifications(context).toMutableList()
        // Deduplicate identical title + message
        current.removeAll { it.title == notification.title && it.message == notification.message }
        current.add(0, notification)
        val trimmed = current.take(50)
        saveList(context, trimmed)
    }

    @Synchronized
    fun clearAll(context: Context) {
        sp(context).edit().remove(KEY_ITEMS).apply()
    }

    @Synchronized
    fun markAllAsRead(context: Context) {
        val current = getNotifications(context).map { it.copy(isRead = true) }
        saveList(context, current)
    }

    fun getUnreadCount(context: Context): Int {
        return getNotifications(context).count { !it.isRead }
    }

    private fun saveList(context: Context, list: List<SmartNotification>) {
        val arr = JSONArray()
        list.forEach { item ->
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("message", item.message)
                put("timestamp", item.timestamp)
                put("type", item.type)
                put("actionText", item.actionText)
                put("actionUrl", item.actionUrl)
                put("targetItemId", item.targetItemId)
                put("isRead", item.isRead)
            }
            arr.put(obj)
        }
        sp(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    // Settings
    fun isEpisodeNotificationsEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_NOTIFY_EPISODES, true)

    fun setEpisodeNotificationsEnabled(context: Context, enabled: Boolean) =
        sp(context).edit().putBoolean(KEY_NOTIFY_EPISODES, enabled).apply()

    fun isExpiryNotificationsEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_NOTIFY_EXPIRY, true)

    fun setExpiryNotificationsEnabled(context: Context, enabled: Boolean) =
        sp(context).edit().putBoolean(KEY_NOTIFY_EXPIRY, enabled).apply()

    /**
     * Checks subscription expiry. If 1-5 days left, sends an alert with Telegram contact link.
     */
    fun checkSubscriptionExpiry(context: Context) {
        if (!isExpiryNotificationsEnabled(context)) return

        val gateSp = context.getSharedPreferences("gate_prefs", Context.MODE_PRIVATE)
        val expiresAtStr = gateSp.getString("vip_expires_at", "")
        val telegram = gateSp.getString("vip_telegram", "https://t.me/apix_tv") ?: "https://t.me/apix_tv"

        if (expiresAtStr.isNullOrBlank()) return

        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val expDate = runCatching { sdf.parse(expiresAtStr) }.getOrNull() ?: return
        val now = Date()
        val diffMs = expDate.time - now.time
        val daysLeft = (diffMs / (1000 * 60 * 60 * 24)).toInt() + 1

        if (daysLeft in 1..5) {
            val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
            val lastAlertDate = sp(context).getString(KEY_LAST_EXPIRY_ALERT_DATE, "")
            if (lastAlertDate != todayStr) {
                sp(context).edit().putString(KEY_LAST_EXPIRY_ALERT_DATE, todayStr).apply()
                addNotification(
                    context,
                    SmartNotification(
                        title = "تنبيه: اقتراب انتهاء الاشتراك",
                        message = "ينتهي اشتراكك خلال $daysLeft أيام (بتاريخ $expiresAtStr). يُرجى التواصل مع المدير لتجديد الاشتراك واستمرار الخدمة.",
                        type = "expiry",
                        actionText = "تواصل مع المدير (Telegram)",
                        actionUrl = telegram,
                    )
                )
            }
        }
    }

    /**
     * Notify user when a new episode of a followed series/anime is released.
     */
    fun notifyNewEpisode(context: Context, seriesTitle: String, seriesId: String, episodeNumber: Int) {
        if (!isEpisodeNotificationsEnabled(context)) return
        addNotification(
            context,
            SmartNotification(
                title = "حلقة جديدة متوفرة!",
                message = "تم إصدار الحلقة $episodeNumber من $seriesTitle. شاهدها الآن بجودة عالية.",
                type = "new_episode",
                actionText = "مشاهدة الآن",
                targetItemId = seriesId,
            )
        )
    }
}
