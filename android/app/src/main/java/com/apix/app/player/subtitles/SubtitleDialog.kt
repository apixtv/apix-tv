package com.apix.app.player.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apix.app.data.SubtitleTrack
import com.apix.app.ui.theme.Gold

private object SubtitleDialogColors {
    val surface = Color(0xFF111111)
    val header = Color(0xFF0A0A0A)
    val selected = Color(0xFF2A2A2A)
    val border = Color(0xFF222222)
}

/** Same two-tab hierarchy as quality/audio; bounded lazy content scrolls on touch and focus. */
@Composable
fun SubtitleDialog(tracks: List<SubtitleTrack>, activeUrl: String?, appearance: SubtitleAppearance,
    onAppearance: (SubtitleAppearance) -> Unit, onSelect: (SubtitleTrack?) -> Unit, onDismiss: () -> Unit,
    subtitleDelayMs: Int, onSubtitleDelayChange: (Int) -> Unit) {
    var tab by remember { mutableStateOf(0) }
    val initialFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val screen = LocalConfiguration.current
    val isTv = (screen.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val portrait = screen.screenHeightDp > screen.screenWidthDp
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        LaunchedEffect(Unit) {
            initialFocus.requestFocus()
            val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            if (window != null) {
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        Column(Modifier.fillMaxWidth(if (portrait) .94f else .45f)
            .fillMaxHeight(if (isTv) .65f else .85f).clip(RoundedCornerShape(12.dp))
            .background(SubtitleDialogColors.surface).border(1.dp, SubtitleDialogColors.border, RoundedCornerShape(12.dp))) {
            Row(Modifier.fillMaxWidth().background(SubtitleDialogColors.header).padding(top = 8.dp)) {
                listOf("الترجمات", "تخصيص").forEachIndexed { index, name ->
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    Column(Modifier.weight(1f)
                        .then(if (index == 0) Modifier.focusRequester(initialFocus) else Modifier)
                        .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(4.dp))
                        .clickable(interactionSource = interaction, indication = null) { tab = index }
                        .focusable(interactionSource = interaction).padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(name, color = if (tab == index) Gold else Color.Gray, fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.width(32.dp).height(2.dp).background(if (tab == index) Gold else Color.Transparent))
                    }
                }
            }
            HorizontalDivider(color = SubtitleDialogColors.border)
            if (tab == 0) {
                LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
                    itemsIndexed(listOf<SubtitleTrack?>(null) + tracks, key = { i, t -> t?.url ?: "off:$i" }) { _, track ->
                        ChoiceRow(track?.label?.ifBlank { track.language } ?: "إيقاف", track?.url == activeUrl) { onSelect(track) }
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(8.dp)) {
                    item { Text("لون الترجمة", color = Gold, modifier = Modifier.padding(10.dp)) }
                    itemsIndexed(listOf("أبيض" to android.graphics.Color.WHITE, "أصفر" to android.graphics.Color.YELLOW,
                        "أخضر" to android.graphics.Color.GREEN, "أزرق فاتح" to android.graphics.Color.CYAN)) { _, option ->
                        ChoiceRow(option.first, appearance.color == option.second) { onAppearance(appearance.copy(color = option.second)) }
                    }
                    item { ChoiceRow("خلفية خلف الكتابة", appearance.background) { onAppearance(appearance.copy(background = !appearance.background)) } }
                    item { Text("سواد الخلفية: ${appearance.opacity}%", color = Gold, modifier = Modifier.padding(10.dp)) }
                    item { Row { ChoiceRow("−", false, Modifier.weight(1f)) { onAppearance(appearance.copy(opacity = (appearance.opacity - 10).coerceAtLeast(0))) }; ChoiceRow("+", false, Modifier.weight(1f)) { onAppearance(appearance.copy(opacity = (appearance.opacity + 10).coerceAtMost(100))) } } }
                    item { Text("حجم الترجمة: ${appearance.size}%", color = Gold, modifier = Modifier.padding(10.dp)) }
                    item { Row { ChoiceRow("−", false, Modifier.weight(1f)) { onAppearance(appearance.copy(size = (appearance.size - 10).coerceAtLeast(50))) }; ChoiceRow("+", false, Modifier.weight(1f)) { onAppearance(appearance.copy(size = (appearance.size + 10).coerceAtMost(200))) } } }
                    item { Text("موضع الترجمة: ${appearance.position}%", color = Gold, modifier = Modifier.padding(10.dp)) }
                    item { Row { ChoiceRow("رفع ↑", false, Modifier.weight(1f)) { onAppearance(appearance.copy(position = (appearance.position + 2).coerceAtMost(45))) }; ChoiceRow("خفض ↓", false, Modifier.weight(1f)) { onAppearance(appearance.copy(position = (appearance.position - 2).coerceAtLeast(0))) } } }
                    item { Text("تأخير الترجمة: ${subtitleDelayMs}ms", color = Gold, modifier = Modifier.padding(10.dp)) }
                    item { Row {
                        ChoiceRow("−1 ث", false, Modifier.weight(1f)) { onSubtitleDelayChange((subtitleDelayMs - 1000).coerceAtLeast(-10000)) }
                        ChoiceRow("−0.1 ث", false, Modifier.weight(1f)) { onSubtitleDelayChange((subtitleDelayMs - 100).coerceAtLeast(-10000)) }
                        ChoiceRow("+0.1 ث", false, Modifier.weight(1f)) { onSubtitleDelayChange((subtitleDelayMs + 100).coerceAtMost(10000)) }
                        ChoiceRow("+1 ث", false, Modifier.weight(1f)) { onSubtitleDelayChange((subtitleDelayMs + 1000).coerceAtMost(10000)) }
                    } }
                    item { ChoiceRow("إعادة ضبط التأخير", subtitleDelayMs == 0) { onSubtitleDelayChange(0) } }
                    item { ChoiceRow("استعادة الافتراضي", false) { onAppearance(SubtitleAppearance()) } }
                }
            }
            HorizontalDivider(color = SubtitleDialogColors.border)
            ChoiceRow("إغلاق", false) { onDismiss() }
        }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(modifier.fillMaxWidth().padding(2.dp).clip(RoundedCornerShape(8.dp))
        .background(if (selected) SubtitleDialogColors.selected else Color.Transparent)
        .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(8.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .focusable(interactionSource = interaction).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (selected || focused) Gold else Color.White, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
    }
}
