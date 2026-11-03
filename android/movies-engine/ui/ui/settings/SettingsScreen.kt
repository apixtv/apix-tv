package com.lagradost.cloudstream3.apix.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.lagradost.cloudstream3.apix.data.*
import com.lagradost.cloudstream3.apix.ui.components.*
import com.lagradost.cloudstream3.apix.ui.theme.*

@Composable
fun SettingsScreen(
    state: ApixUiState,
    onBack: () -> Unit,
    onToggleLanguage: (String) -> Unit,
    onToggleDownloads: (Boolean) -> Unit,
    onToggleBypass: (Boolean) -> Unit,
    onReload: () -> Unit,
    onSyncExtensions: (() -> Unit)? = null,
    onCancelSync: () -> Unit = {},
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState())) {
        AppTopBar(title = "الإعدادات", onBack = onBack)
        Spacer(Modifier.height(6.dp))
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader("عام", onMore = {})
            SettingsRow("اللغة", "العربية / English") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { onToggleLanguage("ar") }, label = { Text("AR") }, colors = AssistChipDefaults.assistChipColors(containerColor = if (state.language == "ar") ApixGold else ApixSurface, labelColor = if (state.language == "ar") Color.Black else Color.White))
                    AssistChip(onClick = { onToggleLanguage("en") }, label = { Text("EN") }, colors = AssistChipDefaults.assistChipColors(containerColor = if (state.language == "en") ApixGold else ApixSurface, labelColor = if (state.language == "en") Color.Black else Color.White))
                }
            }
            SettingsRow("التنزيلات", "إظهار/إخفاء قسم التنزيلات") {
                Switch(checked = state.downloadsEnabled, onCheckedChange = onToggleDownloads, colors = SwitchDefaults.colors(checkedThumbColor = ApixGold, checkedTrackColor = ApixGold.copy(alpha = 0.45f)))
            }
            SettingsRow("تجاوز مزود الخدمة", "تشغيل خاصية التجاوز فقط عند الحاجة") {
                Switch(checked = state.bypassIsp, onCheckedChange = onToggleBypass, colors = SwitchDefaults.colors(checkedThumbColor = ApixGold, checkedTrackColor = ApixGold.copy(alpha = 0.45f)))
            }
            SectionHeader("المزامنة والإضافات", onMore = {})
            SettingsRow("الوركر", if (state.workerStatus.isBlank()) "لم يتم الربط بعد" else state.workerStatus) { 
                TextButton(onClick = onReload) { Text("إعادة تحميل", color = ApixGold) } 
            }
            SettingsRow("إضافات ومصادر المشاهدة", "تنزيل وتحديث الإضافات تلقائياً في الخلفية") {
                Button(
                    onClick = {
                        android.widget.Toast.makeText(context, "جاري بدء فحص وتحميل الإضافات...", android.widget.Toast.LENGTH_SHORT).show()
                        onSyncExtensions?.invoke()
                    },
                    enabled = !state.extensionsSyncing,
                    colors = ButtonDefaults.buttonColors(containerColor = ApixGold, contentColor = Color.Black),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                ) {
                    Text("تحديث الإضافات الآن", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
            }
            val report = state.extensionReport
            if (state.extensionsSyncing) {
                LinearProgressIndicator(progress = { state.bootProgress }, modifier = Modifier.fillMaxWidth(), color = ApixGold)
                Text(state.bootLabel, color = ApixGold, fontSize = 12.sp)
                TextButton(onClick = onCancelSync) { Text("إلغاء المزامنة", color = ApixGold) }
            }
            Text("مستودعات: ${report.repositoriesFetched}/${report.repositoriesExpected} • تنزيلات جديدة: ${report.downloadedCount}", color = MaterialTheme.colorScheme.onSurface)
            Text("إضافات جاهزة: ${report.loadedCount}/${report.expectedPlugins} • مصادر بحث: ${report.providerCount}", color = MaterialTheme.colorScheme.onSurface)
            // Settings already scrolls; render only a bounded page of outcomes at a time.
            var page by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
            val pages = maxOf(1, (report.outcomes.size + 19) / 20)
            val currentPage = page.coerceAtMost(pages - 1)
            report.outcomes.drop(currentPage * 20).take(20).forEach { outcome ->
                val status = when (outcome.load) {
                    com.lagradost.cloudstream3.plugins.ExtensionLoadState.LOADED -> "تم تحميلها بنجاح"
                    com.lagradost.cloudstream3.plugins.ExtensionLoadState.FAILED -> outcome.reason
                    else -> if (outcome.download == com.lagradost.cloudstream3.plugins.ExtensionDownloadState.FAILED)
                        "فشل تنزيلها" else outcome.reason
                }
                Text("${outcome.pluginName} • ${outcome.repository}\n$status", color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp)
            }
            Row {
                TextButton(onClick = { page = maxOf(0, currentPage - 1) }, enabled = currentPage > 0) { Text("السابق") }
                Text("${currentPage + 1}/$pages", color = ApixGold)
                TextButton(onClick = { page = minOf(pages - 1, currentPage + 1) }, enabled = currentPage + 1 < pages) { Text("التالي") }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}
