package com.apix.app.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «الثيمات»: the themes the admin uploaded, with their preview and the active one marked.
 * Picking one downloads it (when needed) and runs the engine's full check before activating;
 * on any failure the current design stays and the reason is shown. Same dialog for the classic
 * hub and for themes (through app.openThemes). Colours follow the theme's `ui.dialog` skin.
 */
@Composable
fun ThemePickerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val skin = PickerSkin
    var catalog by remember { mutableStateOf<ServerThemeSync.Catalog?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(-1) }
    var message by remember { mutableStateOf<String?>(null) }
    val activeId = AndroidThemeEngine.active?.manifest?.themeId // null = التصميم الأصلي

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { ServerThemeSync.fetchCatalog(context) } }
            .onSuccess { catalog = it }
            .onFailure { loadError = "تعذّر جلب قائمة الثيمات. تحقق من الاتصال وحاول مجدداً." }
    }
    // The admin hid the button while the list was open.
    LaunchedEffect(catalog) { if (catalog?.show == false) onDismiss() }

    fun pick(t: ServerThemeSync.CatalogTheme) {
        if (busyId != null) return
        busyId = t.themeId; progress = -1; message = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                ServerThemeSync.installAndActivate(context, t, object : ServerThemeSync.Listener {
                    override fun onDownloadStart(name: String) { progress = 0 }
                    override fun onProgress(percent: Int) { progress = percent }
                    override fun onDone() {}
                })
            }
            busyId = null
            message = r.fold({ "تم تفعيل ${t.name}" }, { "لم يُطبّق الثيم وبقي التصميم الحالي.\n${it.message ?: ""}" })
        }
    }

    Dialog(onDismissRequest = { if (busyId == null) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp).heightIn(max = 620.dp)
                    .clip(RoundedCornerShape(skin.radius.dp)).background(skin.panel)
                    .border(1.dp, skin.border, RoundedCornerShape(skin.radius.dp)).padding(18.dp),
            ) {
                Text("الثيمات", color = skin.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("اختر شكل التطبيق. يُفحص كل ثيم قبل تفعيله.", color = skin.subText, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                val first = remember { FocusRequester() }
                when {
                    loadError != null -> Text(loadError!!, color = skin.text, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
                    catalog == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = skin.accent) }
                    else -> LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            ThemeRow("التصميم الأصلي", "تصميم APiX الافتراضي", null, active = activeId == null, busy = false, progress = -1,
                                enabled = busyId == null, modifier = Modifier.focusRequester(first)) {
                                ServerThemeSync.chooseClassic(context); message = "تم الرجوع للتصميم الأصلي"
                            }
                        }
                        items(catalog!!.themes, key = { it.themeId }) { t ->
                            ThemeRow(t.name, if (t.version.isNotBlank()) "الإصدار ${t.version}" else "", t.previewUrl,
                                active = activeId == t.themeId, busy = busyId == t.themeId, progress = progress, enabled = busyId == null) { pick(t) }
                        }
                        if (catalog!!.themes.isEmpty()) item { Text("لا توجد ثيمات مرفوعة حالياً.", color = skin.subText, fontSize = 14.sp) }
                    }
                }
                message?.let { Spacer(Modifier.height(10.dp)); Text(it, color = skin.text, fontSize = 13.sp) }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = busyId == null) { Text("إغلاق", color = skin.accent) }
                }
                LaunchedEffect(catalog) { if (catalog != null) runCatching { kotlinx.coroutines.delay(80); first.requestFocus() } }
            }
        }
    }
}

@Composable
private fun ThemeRow(
    title: String, subtitle: String, preview: String?, active: Boolean, busy: Boolean, progress: Int,
    enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val skin = PickerSkin
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(skin.rowRadius.dp)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (focused) skin.rowFocus else if (active) skin.rowActive else skin.rowBackground)
            .border(if (focused) 2.dp else 0.dp, if (focused) skin.focusBorder else Color.Transparent, shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled && !active, onClick = onClick)
            .focusable(interactionSource = interaction).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 112.dp, height = 64.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x22FFFFFF)), contentAlignment = Alignment.Center) {
            if (preview != null) AsyncImage(model = preview, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("APiX", color = skin.subText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = skin.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = skin.subText, fontSize = 12.sp, maxLines = 1)
            if (busy) {
                Spacer(Modifier.height(6.dp))
                if (progress in 0..100) LinearProgressIndicator(progress = progress / 100f, color = skin.accent, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(color = skin.accent, modifier = Modifier.fillMaxWidth())
                Text(if (progress in 0..99) "جارٍ التنزيل $progress%" else "جارٍ الفحص والتفعيل…", color = skin.subText, fontSize = 11.sp)
            }
        }
        if (active) Text("مفعّل", color = skin.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(skin.accent).padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/** The theme's `ui.dialog` colours, or the classic gold-on-black look without a theme. */
private object PickerSkin {
    private val d get() = ApixSkin.dialog
    val panel get() = SkinDlg.panel
    val border get() = SkinDlg.border
    val radius: Float get() = d?.radius ?: 18f
    val rowRadius: Float get() = d?.rowRadius ?: 12f
    val title: Color get() = d?.title ?: Color(0xFFFFC94A)
    val text: Color get() = SkinDlg.text
    val subText: Color get() = SkinDlg.subText
    val accent: Color get() = SkinDlg.accent(Color(0xFFFFC94A))
    val onAccent: Color get() = d?.onAccent ?: Color.Black
    val rowBackground: Color get() = d?.rowBg ?: Color(0x14FFFFFF)
    val rowActive: Color get() = SkinDlg.rowActive
    val rowFocus: Color get() = SkinDlg.rowFocus
    val focusBorder: Color get() = SkinDlg.focusBorder
}
