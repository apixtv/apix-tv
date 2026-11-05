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
            if (state.extensionsSyncing) {
                LinearProgressIndicator(progress = { state.bootProgress }, modifier = Modifier.fillMaxWidth(), color = ApixGold)
                Text(state.bootLabel, color = ApixGold, fontSize = 12.sp)
                TextButton(onClick = onCancelSync) { Text("إلغاء المزامنة", color = ApixGold) }
            }
            Text("الإضافات المثبتة: ${state.installedExtensionCount}", color = MaterialTheme.colorScheme.onSurface, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }
        Spacer(Modifier.height(32.dp))
    }
}
