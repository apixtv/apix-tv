package com.apix.app.ui.Home
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apix.app.GateActivity
import com.apix.app.ui.Home.Movies.engine.MovieGateway
import com.apix.app.ui.theme.Gold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenThemes: (() -> Unit)? = null) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("gate_prefs", 0) }
    val code = prefs.getString("bypass_code_used", "").orEmpty()
    var active by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf(prefs.getInt("vip_device_count", -1)) }
    var max by remember { mutableStateOf(prefs.getInt("vip_max_devices", -1)) }
    LaunchedEffect(code) {
        val account = withContext(Dispatchers.IO) { runCatching {
            MovieGateway(context).post(org.json.JSONObject().put("action", "account"))
        }.getOrNull() }
        if (account != null) {
            active = account.optBoolean("active", false); checked = true
            count = account.optInt("device_count", -1); max = account.optInt("max_devices", -1)
            prefs.edit().putInt("vip_device_count", count).putInt("vip_max_devices", max).apply()
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        TextButton(onClick = onBack) { Text("رجوع") }
        Text("الإعدادات", style = MaterialTheme.typography.headlineMedium)
        var showNotificationsDialog by remember { mutableStateOf(false) }
        var showProfileDialog by remember { mutableStateOf(false) }

        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("حساب VIP / كود التفعيل", color = Gold, style = MaterialTheme.typography.titleLarge)
                Text(code.ifBlank { "لا يوجد كود تفعيل" })
                Text(if (checked && active) "مفعل" else if (checked) "غير مفعل" else "الحالة غير مؤكدة", color = if (active) Gold else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (count >= 0 && max > 0) "$count من $max أجهزة" else "عدد الأجهزة غير متاح")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { showProfileDialog = true }) { Text("معلومات الجهاز") }
                    Button(onClick = { showNotificationsDialog = true }) { Text("الإشعارات الذكية") }
                }
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        prefs.edit().clear().commit()
                        com.apix.app.vip.VipCache(context).clear()
                        com.apix.app.security.Enforcement.wipeChannelCache(context)
                        context.startActivity(Intent(context, GateActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        (context as? Activity)?.finish()
                    }
                ) { Text("تغيير الكود / تسجيل الخروج") }
            }
        }

        if (onOpenThemes != null) {
            Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("المظهر والثيمات", color = Gold, style = MaterialTheme.typography.titleLarge)
                    val active = com.apix.app.theme.AndroidThemeEngine.active
                    Text(active?.let { "الثيم الحالي: ${it.manifest.name}" } ?: "المظهر الحالي: الكلاسيكي")
                    Button(onClick = onOpenThemes) { Text("إدارة الثيمات") }
                }
            }
        }

        if (showProfileDialog) {
            ProfileDialog(onDismiss = { showProfileDialog = false })
        }
        if (showNotificationsDialog) {
            SmartNotificationsDialog(
                onDismiss = { showNotificationsDialog = false },
                onOpenItem = { targetItemId ->
                    runCatching {
                        context.startActivity(
                            Intent(context, com.apix.app.ui.Home.Movies.ApixLauncherActivity::class.java).apply {
                                putExtra("open_item_id", targetItemId)
                            }
                        )
                    }
                }
            )
        }
    }
}
