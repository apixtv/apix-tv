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
fun SettingsScreen(onBack: () -> Unit) {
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
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val logout = {
        prefs.edit().clear().commit()
        com.apix.app.vip.VipCache(context).clear()
        com.apix.app.security.Enforcement.wipeChannelCache(context)
        context.startActivity(Intent(context, GateActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        (context as? Activity)?.finish()
    }
    var refreshKey by remember { mutableStateOf(0) }
    LaunchedEffect(refreshKey) {
        if (refreshKey == 0) return@LaunchedEffect
        val account = withContext(Dispatchers.IO) { runCatching {
            MovieGateway(context).post(org.json.JSONObject().put("action", "account"))
        }.getOrNull() }
        if (account != null) {
            active = account.optBoolean("active", false); checked = true
            count = account.optInt("device_count", -1); max = account.optInt("max_devices", -1)
        }
    }

    // Runtime 1.2: a theme that defines `app.settings` draws this page; the dialogs stay native.
    val themed = remember { com.apix.app.theme.AndroidThemeEngine.activeFor(context, "app.settings") }
    if (themed != null) {
        val ua = com.apix.app.theme.ApixSkin
        val items = ua.arrange(listOf(
            mapOf("id" to "account", "label" to "الحساب والجهاز", "subtitle" to "معلومات الجهاز والاشتراك", "icon" to "iosPerson"),
            mapOf("id" to "notifications", "label" to "الإشعارات الذكية", "subtitle" to "تنبيهات الحلقات والإصدارات", "icon" to "iosBell"),
            mapOf("id" to "logout", "label" to "تغيير الكود / تسجيل الخروج", "subtitle" to "العودة إلى شاشة الدخول", "icon" to "iosLogout", "danger" to true),
        ), { it["id"] as String }, ua.settingsOrder, ua.hiddenSettings)
        Box(Modifier.fillMaxSize()) {
            com.apix.app.theme.ThemedAppScreen(themed, "app.settings", mapOf(
                "account" to mapOf(
                    "code" to code.ifBlank { "لا يوجد كود تفعيل" }, "hasCode" to code.isNotBlank(),
                    "active" to (checked && active), "checked" to checked,
                    "status" to (if (checked && active) "مفعل" else if (checked) "غير مفعل" else "الحالة غير مؤكدة"),
                    "deviceCount" to count, "maxDevices" to max,
                    "devices" to (if (count >= 0 && max > 0) "$count من $max أجهزة" else "عدد الأجهزة غير متاح"),
                    "items" to items, "confirmLogout" to confirmLogout,
                ),
            ), mapOf(
                "navigation.back" to com.apix.app.theme.themeAct { onBack() },
                "account.refresh" to com.apix.app.theme.themeAct { refreshKey++ },
                "account.openDeviceInfo" to com.apix.app.theme.themeAct { showProfileDialog = true },
                "account.openNotifications" to com.apix.app.theme.themeAct { showNotificationsDialog = true },
                "account.logout" to com.apix.app.theme.themeAct { confirmLogout = true },
                "settings.open" to com.apix.app.theme.themeAct { a ->
                    when (a["id"]?.toString()) {
                        "account" -> showProfileDialog = true
                        "notifications" -> showNotificationsDialog = true
                        "logout" -> confirmLogout = true
                    }
                },
            ))
            HomeSettingsDialogs(showProfileDialog, { showProfileDialog = false }, showNotificationsDialog, { showNotificationsDialog = false })
            if (confirmLogout) LogoutConfirm(onConfirm = { confirmLogout = false; logout() }, onDismiss = { confirmLogout = false })
        }
        return
    }

    val sk = com.apix.app.theme.ApixSkin.screen
    Column(Modifier.fillMaxSize().background(sk?.background ?: androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.background)).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        TextButton(onClick = onBack) { Text("رجوع", color = sk?.accent ?: androidx.compose.ui.graphics.Color.Unspecified) }
        Text("الإعدادات", style = MaterialTheme.typography.headlineMedium, color = sk?.text ?: androidx.compose.ui.graphics.Color.Unspecified)

        Surface(color = sk?.surface ?: MaterialTheme.colorScheme.surface, contentColor = sk?.text ?: MaterialTheme.colorScheme.onSurface,
            shape = sk?.let { androidx.compose.foundation.shape.RoundedCornerShape(it.radius.dp) } ?: MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("حساب VIP / كود التفعيل", color = sk?.accent ?: Gold, style = MaterialTheme.typography.titleLarge)
                Text(code.ifBlank { "لا يوجد كود تفعيل" })
                Text(if (checked && active) "مفعل" else if (checked) "غير مفعل" else "الحالة غير مؤكدة", color = if (active) Gold else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (count >= 0 && max > 0) "$count من $max أجهزة" else "عدد الأجهزة غير متاح")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val bc = sk?.let { ButtonDefaults.buttonColors(containerColor = it.buttonBackground, contentColor = it.buttonText) } ?: ButtonDefaults.buttonColors()
                    Button(onClick = { showProfileDialog = true }, colors = bc) { Text("معلومات الجهاز") }
                    Button(onClick = { showNotificationsDialog = true }, colors = bc) { Text("الإشعارات الذكية") }
                }
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = sk?.danger ?: MaterialTheme.colorScheme.error),
                    onClick = { logout() }
                ) { Text("تغيير الكود / تسجيل الخروج") }
            }
        }

        HomeSettingsDialogs(showProfileDialog, { showProfileDialog = false }, showNotificationsDialog, { showNotificationsDialog = false })
    }
}


@Composable
private fun HomeSettingsDialogs(profile: Boolean, closeProfile: () -> Unit, notifications: Boolean, closeNotifications: () -> Unit) {
    val context = LocalContext.current
    if (profile) ProfileDialog(onDismiss = closeProfile)
    if (notifications) {
        SmartNotificationsDialog(
            onDismiss = closeNotifications,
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

@Composable
private fun LogoutConfirm(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val sk = com.apix.app.theme.ApixSkin.screen
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = sk?.surface2 ?: AlertDialogDefaults.containerColor,
        titleContentColor = sk?.text ?: AlertDialogDefaults.titleContentColor,
        textContentColor = sk?.text2 ?: AlertDialogDefaults.textContentColor,
        title = { Text("تغيير الكود") },
        text = { Text("سيتم تسجيل الخروج والعودة إلى شاشة إدخال الكود. هل تريد المتابعة؟") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("تسجيل الخروج", color = sk?.danger ?: MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = sk?.text ?: androidx.compose.ui.graphics.Color.Unspecified) } },
    )
}
