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
    var expiry by remember { mutableStateOf<Long>(runCatching { com.apix.app.vip.VipCache(context).expiresAt() }.getOrDefault(0L)) }
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { runCatching { MovieGateway(context).post(org.json.JSONObject().put("action", "account")) } }
        result.onSuccess { a ->
            status = if (a.optBoolean("active")) "مفعّل" else "غير مفعّل"
            val count = a.optInt("device_count", -1); val max = a.optInt("max_devices", -1)
            devices = if (count >= 0 && max > 0) "$count من $max أجهزة" else "غير متاح"
            val raw = a.optString("expires_at").takeIf { it.isNotBlank() && it != "null" }
            raw?.let { r -> runCatching { java.time.Instant.parse(r).toEpochMilli() }.getOrNull() }?.let { expiry = it }
        }.onFailure { status = it.message ?: "تعذر التحقق من الاشتراك" }
    }
    val expiryText = if (expiry > 0) SimpleDateFormat("yyyy/MM/dd", Locale.US).format(java.util.Date(expiry)) else "غير محدد"
    val daysLeft = if (expiry > 0) ((expiry - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) else null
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
