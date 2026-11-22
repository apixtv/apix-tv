package com.apix.app.ui.Home.Movies.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.apix.app.ui.Home.Movies.data.VegaExtensionDownloadNotification
import com.apix.app.ui.Home.Movies.engine.VegaProviderEngine
import com.apix.app.ui.Home.Movies.engine.VegaProviderRepository
import com.apix.app.ui.Home.Movies.ui.components.AppTopBar
import com.apix.app.ui.Home.Movies.ui.theme.ApixBackground
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

@Composable
fun VegaProviderSettingsScreen(context: Context, onBack: () -> Unit) {
    val engine = remember(context) { VegaProviderEngine(context) }
    val scope = rememberCoroutineScope()
    var reports by remember { mutableStateOf<List<VegaProviderEngine.RepositoryInstallResult>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var forceRefresh by remember { mutableStateOf(false) }

    fun load(force: Boolean) {
        scope.launch {
            loading = true
            forceRefresh = force
            var downloadStarted = false
            try {
                reports = withContext(Dispatchers.IO) {
                    engine.prepareAll(forceRefresh = force) { stage ->
                        if (stage.contains("تنزيل حزمة مصادر Vega")) {
                            downloadStarted = true
                            VegaExtensionDownloadNotification.downloading(context.applicationContext)
                        }
                    }
                }
                if (downloadStarted) {
                    if (reports.isNotEmpty() && reports.all { it.snapshot != null }) {
                        VegaExtensionDownloadNotification.completed(context.applicationContext)
                    } else {
                        VegaExtensionDownloadNotification.failed(context.applicationContext)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                reports = emptyList()
                VegaExtensionDownloadNotification.failed(context.applicationContext)
                android.util.Log.w("VegaDiagnostics", "Repository inspection failed", error)
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(engine) { load(false) }

    val snapshots = reports.mapNotNull { it.snapshot }
    val providers = snapshots.flatMap { it.providers }
    val enabledCount = providers.count { !it.disabled }
    val completeCount = providers.count {
        !it.disabled && it.role == VegaProviderRepository.ProviderRole.FULL_PROVIDER
    }

    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AppTopBar("تشخيص مصادر Vega", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "هذه القائمة تُقرأ من manifest.json وملفات dist المثبتة فعلياً على الجهاز، وليست أسماء ثابتة أو إعدادات يدوية.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { load(false) }, enabled = !loading) { Text("تحديث الحالة") }
                    Button(onClick = { load(true) }, enabled = !loading) { Text("إعادة تنزيل الإضافات") }
                }
                if (loading) {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(color = ApixGold)
                        Text(
                            if (forceRefresh) "جارٍ تنزيل المستودعات وفحصها…" else "جارٍ فحص الملفات المثبتة…",
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InventoryCount("المستودعات", reports.size, Modifier.weight(1f))
                    InventoryCount("الإضافات", providers.size, Modifier.weight(1f))
                    InventoryCount("المفعّلة", enabledCount, Modifier.weight(1f))
                    InventoryCount("المكتملة", completeCount, Modifier.weight(1f))
                }
            }
            if (!loading && reports.isEmpty()) {
                item {
                    Text("لم يصل أي رابط مستودع من محرك المصادر 3.", color = MaterialTheme.colorScheme.error)
                }
            }
            items(reports, key = { it.repositoryUrl }) { report ->
                val snapshot = report.snapshot
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            report.repositoryUrl,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (snapshot == null) {
                            Text("فشل تنزيل هذا المستودع أو تثبيته", color = MaterialTheme.colorScheme.error)
                            Text(
                                report.error ?: "لم يرجع المحرك تفاصيل الخطأ",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                "تم التثبيت • ${snapshot.providers.size} إضافة • ${snapshot.providers.count { !it.disabled }} مفعّلة",
                                color = ApixGold,
                            )
                            Text(
                                "آخر تثبيت: ${Date(snapshot.installedAt)}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text("ملفات الإضافات الفعلية:", color = MaterialTheme.colorScheme.onSurface)
                            snapshot.providers.forEach { provider ->
                                val role = when (provider.role) {
                                    VegaProviderRepository.ProviderRole.FULL_PROVIDER -> "مصدر مكتمل"
                                    VegaProviderRepository.ProviderRole.STREAM_HELPER -> "مساعد بث"
                                    VegaProviderRepository.ProviderRole.PARTIAL -> "ملفات ناقصة"
                                }
                                Column(
                                    Modifier.fillMaxWidth().padding(top = 6.dp, start = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            provider.displayName,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            if (provider.disabled) "معطّلة" else role,
                                            color = if (provider.disabled) MaterialTheme.colorScheme.onSurfaceVariant else ApixGold,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Text(
                                        "${provider.value} • v${provider.version}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        "الملفات: ${provider.modules.sorted().joinToString(", ").ifBlank { "لا توجد ملفات صالحة" }}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InventoryCount(label: String, value: Int, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), color = ApixGold, style = MaterialTheme.typography.titleLarge)
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
