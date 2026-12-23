package com.apix.app.ui.Home.Movies.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apix.app.security.DeviceIntegrity
import com.apix.app.ui.Home.Movies.engine.MovieGateway
import com.apix.app.ui.Home.Movies.ui.components.*
import com.apix.app.ui.Home.Movies.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

/** Separate subscription / device page: status, devices, and the real expiry date from the server. */
@Composable
fun AccountScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val code = remember {
        context.getSharedPreferences("gate_prefs", 0).getString("bypass_code_used", "").orEmpty().trim()
    }
    var status by remember { mutableStateOf("جارٍ التحقق…") }
    var devices by remember { mutableStateOf("—") }
    var refreshKey by remember { mutableStateOf(0) }
    var checked by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }
    var deviceCount by remember { mutableStateOf(-1) }
    var maxDevices by remember { mutableStateOf(-1) }
    var expiry by remember { mutableStateOf<Long>(runCatching { com.apix.app.vip.VipCache(context).expiresAt() }.getOrDefault(0L)) }
    LaunchedEffect(refreshKey) {
        val result = withContext(Dispatchers.IO) { runCatching { MovieGateway(context).post(org.json.JSONObject().put("action", "account")) } }
        result.onSuccess { a ->
            status = if (a.optBoolean("active")) "مفعّل" else "غير مفعّل"
            checked = true; active = a.optBoolean("active")
            val count = a.optInt("device_count", -1); val max = a.optInt("max_devices", -1)
            deviceCount = count; maxDevices = max
            devices = if (count >= 0 && max > 0) "$count من $max أجهزة" else "غير متاح"
            val raw = a.optString("expires_at").takeIf { it.isNotBlank() && it != "null" }
            raw?.let { r -> runCatching { java.time.Instant.parse(r).toEpochMilli() }.getOrNull() }?.let { expiry = it }
        }.onFailure { status = it.message ?: "تعذر التحقق من الاشتراك" }
    }
    val expiryText = if (expiry > 0) SimpleDateFormat("yyyy/MM/dd", Locale.US).format(java.util.Date(expiry)) else "غير محدد"
    val daysLeft = if (expiry > 0) ((expiry - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) else null
    val themed = com.apix.app.theme.themeFor("movies.account")
    if (themed != null) {
        val masked = if (code.length > 4) "••••" + code.takeLast(4) else code.ifBlank { "لا يوجد" }
        val device = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE}"
        val deviceId = runCatching { DeviceIntegrity.deviceId(context) }.getOrDefault("—")
        val rows = listOf(
            mapOf("id" to "status", "label" to "الاشتراك", "value" to status, "icon" to "iosPerson"),
            mapOf("id" to "expiry", "label" to "موعد انتهاء الاشتراك", "value" to expiryText + (daysLeft?.let { " • متبقٍ $it يوم" } ?: ""), "icon" to "calendar"),
            mapOf("id" to "code", "label" to "كود VIP", "value" to masked, "icon" to "lock"),
            mapOf("id" to "devices", "label" to "الأجهزة المرتبطة", "value" to devices, "icon" to "tv"),
            mapOf("id" to "device", "label" to "هذا الجهاز", "value" to device, "icon" to "info"),
            mapOf("id" to "deviceId", "label" to "معرّف الجهاز", "value" to deviceId, "icon" to "info"),
        )
        com.apix.app.theme.ThemedAppScreen(themed, "movies.account", mapOf("account" to mapOf(
            "title" to "الحساب والجهاز", "status" to status, "checked" to checked, "active" to (checked && active),
            "code" to masked, "hasCode" to code.isNotBlank(), "expiryText" to expiryText, "hasExpiry" to (expiry > 0),
            "daysLeft" to (daysLeft ?: -1L), "daysLeftText" to (daysLeft?.let { "متبقٍ $it يوم" } ?: ""),
            "devices" to devices, "deviceCount" to deviceCount, "maxDevices" to maxDevices,
            "device" to device, "deviceId" to deviceId, "items" to rows, "rows" to rows,
        )), mapOf(
            "navigation.back" to com.apix.app.theme.themeAct { onBack() },
            "account.refresh" to com.apix.app.theme.themeAct { status = "جارٍ التحقق…"; refreshKey++ },
        ))
        return
    }
    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AppTopBar("الحساب والجهاز", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingsRow("الاشتراك", status) {}
            SettingsRow("موعد انتهاء الاشتراك", expiryText + (daysLeft?.let { " • متبقٍ $it يوم" } ?: "")) {}
            SettingsRow("كود VIP", if (code.length > 4) "••••" + code.takeLast(4) else code.ifBlank { "لا يوجد" }) {}
            SettingsRow("الأجهزة المرتبطة", devices) {}
            SettingsRow("هذا الجهاز", "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE}") {}
            SettingsRow("معرّف الجهاز", runCatching { DeviceIntegrity.deviceId(context) }.getOrDefault("—")) {}
        }
    }
}
