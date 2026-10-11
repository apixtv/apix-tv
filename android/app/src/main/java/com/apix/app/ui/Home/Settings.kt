package com.apix.app.ui.Home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.iptv.IptvManager
import com.lagradost.cloudstream3.apix.iptv.IptvAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Gold = Color(0xFFFFC94A)

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF050505)),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(0.86f).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("الإعدادات", color = Color.White, fontSize = 30.sp)
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Gold)
                    }
                }
                IptvSection()
                SettingsItem("المظهر", "إعدادات واجهة التطبيق")
                SettingsItem("عن APiX", "معلومات التطبيق والإصدار")
            }
        }
    }
}

/** IPTV account + switch between the app server and the IPTV server. */
@Composable
private fun IptvSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(IptvAccount.load(ctx)) }
    var iptvMode by remember { mutableStateOf(IptvAccount.mode(ctx) == IptvAccount.MODE_IPTV) }
    var name by remember { mutableStateOf(saved?.name ?: "") }
    var host by remember { mutableStateOf(saved?.host ?: "") }
    var user by remember { mutableStateOf(saved?.user ?: "") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var useTs by remember {
        mutableStateOf(ctx.getSharedPreferences("iptv_prefs", 0).getString("iptv_link_format", "m3u8") == "ts")
    }

    Column(
        modifier = Modifier.fillMaxWidth()
            .background(Color(0xFF121212), RoundedCornerShape(18.dp))
            .border(1.dp, Gold.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("حساب IPTV", color = Gold, fontSize = 20.sp)
        val exp = IptvAccount.expiry(ctx)
        Text(
            when {
                saved == null -> "لا يوجد حساب محفوظ — يعمل التطبيق على سيرفر التطبيق الأصلي"
                exp > 0 -> "الحساب: ${saved!!.name} · ينتهي ${SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(exp))}"
                else -> "الحساب: ${saved!!.name} · اشتراك غير محدود"
            },
            color = Color(0xFFB8B0A0), fontSize = 13.sp
        )

        if (saved != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (iptvMode) "المصدر: سيرفر IPTV" else "المصدر: سيرفر التطبيق", color = Color.White, fontSize = 16.sp,
                    modifier = Modifier.weight(1f))
                Switch(
                    checked = iptvMode,
                    onCheckedChange = {
                        iptvMode = it
                        IptvAccount.setMode(ctx, if (it) IptvAccount.MODE_IPTV else IptvAccount.MODE_APP)
                        Toast.makeText(ctx, "سيتم تحميل القنوات من المصدر الجديد", Toast.LENGTH_SHORT).show()
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = Gold)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("صيغة البث: ${if (useTs) "TS" else "M3U8"}", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Switch(checked = useTs, onCheckedChange = {
                    useTs = it
                    ctx.getSharedPreferences("iptv_prefs", 0).edit().putString("iptv_link_format", if (it) "ts" else "m3u8").apply()
                }, colors = SwitchDefaults.colors(checkedTrackColor = Gold))
            }
        }

        Field(name, { name = it }, "اسم الحساب")
        Field(host, { host = it }, "رابط السيرفر (http://host:port)", KeyboardType.Uri)
        Field(user, { user = it }, "اسم المستخدم")
        Field(pass, { pass = it }, if (saved != null) "كلمة المرور (اتركها فارغة للإبقاء)" else "كلمة المرور", KeyboardType.Password, true)

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    val p = pass.ifBlank { saved?.pass ?: "" }
                    if (host.isBlank() || user.isBlank() || p.isBlank()) {
                        Toast.makeText(ctx, "أكمل بيانات الحساب", Toast.LENGTH_SHORT).show(); return@Button
                    }
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { IptvManager.login(ctx, name, host, user, p) }
                        busy = false
                        Toast.makeText(ctx, r.message, Toast.LENGTH_LONG).show()
                        if (r.ok) { saved = IptvAccount.load(ctx); iptvMode = true; pass = "" }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)
            ) { Text(if (busy) "جارٍ التحقق…" else "حفظ وتفعيل") }

            if (saved != null) {
                Button(
                    onClick = {
                        IptvManager.logout(ctx)
                        saved = null; iptvMode = false; name = ""; host = ""; user = ""; pass = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2A2A2A), contentColor = Color.White)
                ) { Text("حذف الحساب") }
            }
        }
    }
}

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, label: String,
    type: KeyboardType = KeyboardType.Text, secret: Boolean = false
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Gold, unfocusedBorderColor = Color(0xFF3A3A3A),
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedLabelColor = Gold, unfocusedLabelColor = Color(0xFF8E877A), cursorColor = Gold
        )
    )
}

@Composable
private fun SettingsItem(title: String, subtitle: String) {
    val source = remember { MutableInteractionSource() }
    val focused = source.collectIsFocusedAsState().value
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF121212), RoundedCornerShape(18.dp))
            .border(if (focused) 2.dp else 1.dp, if (focused) Gold else Color(0xFF2A2A2A), RoundedCornerShape(18.dp))
            .focusable(interactionSource = source)
            .clickable(interactionSource = source, indication = null) {}
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(title, color = Color.White, fontSize = 18.sp)
            Spacer(Modifier.width(4.dp))
            Text(subtitle, color = Color(0xFF8E877A), fontSize = 13.sp)
        }
    }
}
