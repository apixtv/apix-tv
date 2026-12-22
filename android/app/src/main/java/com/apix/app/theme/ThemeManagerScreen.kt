package com.apix.app.theme

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apix.app.ui.theme.Gold
import com.apix.theme.core.InstalledTheme
import com.apix.theme.core.ThemeImportResult
import com.apix.theme.core.ThemePackage
import com.apix.theme.core.ThemeTrust
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Classic-styled theme manager: import ZIP, preview, apply, remove, restore Classic. */
@Composable
fun ThemeManagerScreen(onBack: () -> Unit, onPreview: (ThemePackage) -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { AndroidThemeEngine.repository(context) }
    var themes by remember { mutableStateOf<List<InstalledTheme>>(emptyList()) }
    var activeId by remember { mutableStateOf(repo.activeId()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(AndroidThemeEngine.recoveredFrom?.let { "تعذر عرض الثيم \"$it\" في التشغيل السابق، فأُعيد المظهر السابق تلقائياً." }) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }

    suspend fun reload() {
        themes = withContext(Dispatchers.IO) { repo.installed() }
        activeId = repo.activeId()
    }
    LaunchedEffect(Unit) { reload() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true; errors = emptyList(); message = null
            val result = withContext(Dispatchers.IO) {
                val tmp = File(context.cacheDir, "theme-import-${System.nanoTime()}.zip")
                try {
                    val limit = 64L * 1024 * 1024
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024); var total = 0L
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                total += n; if (total > limit) return@withContext ThemeImportResult.Rejected("TOO_LARGE", emptyList())
                                out.write(buf, 0, n)
                            }
                        }
                    } ?: return@withContext ThemeImportResult.Rejected("UNREADABLE", emptyList())
                    repo.importZip(tmp)
                } finally { tmp.delete() }
            }
            when (result) {
                is ThemeImportResult.Installed -> {
                    message = "تم تثبيت \"${result.theme.name}\" ${result.theme.version}" +
                        if (result.warnings.isNotEmpty()) " مع ${result.warnings.size} تنبيه" else ""
                    errors = result.warnings.take(20).map { "${it.path}: ${it.message}" }
                }
                is ThemeImportResult.Rejected -> {
                    message = "رُفضت الحزمة (${result.code})"
                    errors = result.issues.take(30).map { "${it.path}: ${it.message}" }
                }
            }
            reload(); busy = false
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) { Text("رجوع") }
        Text("الثيمات", style = MaterialTheme.typography.headlineMedium)
        Text("المظهر الكلاسيكي يبقى متاحاً دائماً. الثيمات حزم تصميم فقط (بدون أي كود)، وتُفحص قبل التثبيت.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(enabled = !busy, onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }) { Text("استيراد ثيم ZIP") }
            OutlinedButton(enabled = !busy && activeId != null, onClick = {
                repo.restoreClassic(); AndroidThemeEngine.refresh(context); activeId = null; message = "تمت استعادة المظهر الكلاسيكي"
            }) { Text("استعادة الكلاسيكي") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        message?.let { Text(it, color = Gold) }
        errors.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
            item {
                ThemeRow("الكلاسيكي", "المظهر الأصلي للتطبيق", null, activeId == null, null) {}
            }
            items(themes, key = { it.themeId }) { t ->
                val previewFile = t.previews.firstOrNull()?.let { File(File(File(context.filesDir, "theme-engine/themes"), t.themeId), it) }
                ThemeRow(
                    "${t.name}  ${t.version}",
                    listOf(t.author, t.description).filter { it.isNotBlank() }.joinToString(" — "),
                    t.trust, activeId == t.themeId, previewFile,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { repo.load(t.themeId)?.let(onPreview) ?: run { message = "تعذر تحميل الثيم" } }) { Text("معاينة") }
                        Button(enabled = activeId != t.themeId, onClick = {
                            repo.activate(t.themeId).onSuccess { AndroidThemeEngine.refresh(context); activeId = t.themeId; message = "تم تطبيق \"${t.name}\"" }
                                .onFailure { message = it.message }
                        }) { Text("تطبيق") }
                        TextButton(onClick = { repo.remove(t.themeId); AndroidThemeEngine.refresh(context); scope.launch { reload() } }) { Text("حذف") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeRow(title: String, subtitle: String, trust: ThemeTrust?, active: Boolean, preview: File?, actions: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium,
        border = if (active) androidx.compose.foundation.BorderStroke(2.dp, Gold) else null) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val bmp = remember(preview) { preview?.let { AndroidThemeEngine.services.decodeImage(it) } }
            if (bmp != null) Image(bmp, null, Modifier.size(width = 120.dp, height = 68.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (active) Gold else MaterialTheme.colorScheme.onSurface)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                trust?.let {
                    Text(
                        when (it) { ThemeTrust.TRUSTED_PUBLISHER -> "موقّع من ناشر موثوق"; ThemeTrust.UNTRUSTED_LOCAL -> "غير موثّق — استيراد محلي" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (it == ThemeTrust.TRUSTED_PUBLISHER) Color(0xFF7BD88F) else Color(0xFFE0B04A),
                    )
                }
                if (active) Text("مفعّل", color = Gold, style = MaterialTheme.typography.labelMedium)
                actions()
            }
        }
    }
}
