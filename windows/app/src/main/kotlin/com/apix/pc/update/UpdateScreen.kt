package com.apix.pc.update

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.pc.ui.theme.Gold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.exitProcess

/**
 * Full-screen update page, same role as Android's internal update page: a forced update
 * cannot be dismissed; an optional one shows "لاحقاً".
 */
@Composable
fun UpdateScreen(update: WindowsUpdate, onLater: () -> Unit) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf(false) }

    fun start() {
        error = null
        if (!WindowsUpdater.isDirectInstaller(update)) {
            WindowsUpdater.openInBrowser(update.downloadUrl)
            return
        }
        progress = 0f
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { WindowsUpdater.download(update) { p -> progress = p } }
            }
            result.onSuccess { file ->
                installing = true
                runCatching { WindowsUpdater.launchInstaller(file) }
                    .onSuccess { kotlinx.coroutines.delay(800); exitProcess(0) }
                    .onFailure { installing = false; progress = null; error = "تعذر تشغيل المثبّت: ${it.message}" }
            }.onFailure { progress = null; error = it.message ?: "فشل تنزيل التحديث" }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF0B0906), Color.Black))
            ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(0.9f)
                    .background(Color(0xFF14120E), RoundedCornerShape(24.dp))
                    .border(1.5.dp, Gold, RoundedCornerShape(24.dp))
                    .padding(28.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.SystemUpdate, null, tint = Gold, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    if (update.forceUpdate) "تحديث إجباري" else "تحديث جديد متوفر",
                    color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold
                )
                if (update.versionName.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("الإصدار ${update.versionName}  •  الحالي ${WindowsUpdater.currentVersion}",
                        color = Gold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    update.message.ifBlank { "يرجى تحديث التطبيق للاستمرار في استخدام APiX TV." },
                    color = Color(0xFFDDDDDD), fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 22.sp
                )
                Spacer(Modifier.height(22.dp))
                val p = progress
                if (p != null) {
                    if (p < 0f) LinearProgressIndicator(color = Gold, trackColor = Color(0xFF333333), modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { p }, color = Gold, trackColor = Color(0xFF333333), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (installing) "جارٍ تشغيل المثبّت…" else if (p < 0f) "جارٍ التنزيل…" else "جارٍ التنزيل ${(p * 100).toInt()}%",
                        color = Color.White, fontSize = 13.sp
                    )
                } else {
                    Button(
                        onClick = ::start,
                        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) { Text("تحديث الآن", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                    if (!update.forceUpdate) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onLater, modifier = Modifier.fillMaxWidth()) {
                            Text("لاحقاً", color = Color(0xFFAAAAAA))
                        }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
