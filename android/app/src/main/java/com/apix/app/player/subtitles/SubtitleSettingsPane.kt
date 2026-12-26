package com.apix.app.player.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.theme.ApixSkin
import com.apix.app.theme.SkinDlg
import com.apix.app.ui.theme.Gold as ClassicGold
import java.util.Locale

/**
 * "تخصيص" tab: one clear main list, each setting opens its own sub-page
 * (same drill-down idea as the language → tracks list).
 */
enum class SubtitleSettingsPage(val title: String) {
    TIMING("توقيت الترجمة (تقديم / تأخير)"),
    SIZE("حجم الخط"),
    TEXT_COLOR("لون النص"),
    BACKGROUND("خلفية الترجمة"),
    EDGE("حدود النص"),
    FONT("سُمك الخط"),
    POSITION("موضع الترجمة"),
}

private val Accent: Color get() = SkinDlg.accent(ClassicGold)
private val SelectedBg: Color get() = if (ApixSkin.dialog != null) SkinDlg.rowActive else Color(0xFF222222)

const val SUBTITLE_DELAY_LIMIT_MS = 60_000

private val TEXT_COLORS = listOf(
    "أبيض" to android.graphics.Color.WHITE,
    "أصفر" to 0xFFFFEB3B.toInt(),
    "ذهبي" to 0xFFFFC107.toInt(),
    "أخضر" to 0xFF69F0AE.toInt(),
    "أزرق فاتح" to 0xFF4FC3F7.toInt(),
    "برتقالي" to 0xFFFFA726.toInt(),
    "وردي" to 0xFFF48FB1.toInt(),
    "رمادي فاتح" to 0xFFBDBDBD.toInt(),
)
private val BG_COLORS = listOf(
    "أسود" to android.graphics.Color.BLACK,
    "رمادي داكن" to 0xFF424242.toInt(),
    "أزرق داكن" to 0xFF0D2B52.toInt(),
    "بني داكن" to 0xFF3E2723.toInt(),
    "أبيض" to android.graphics.Color.WHITE,
)
private val EDGES = listOf(
    "بدون حدود" to SubtitleAppearance.EDGE_NONE,
    "إطار حول الحروف" to SubtitleAppearance.EDGE_OUTLINE,
    "ظل" to SubtitleAppearance.EDGE_SHADOW,
    "بارز" to SubtitleAppearance.EDGE_RAISED,
    "محفور" to SubtitleAppearance.EDGE_DEPRESSED,
)
private val SIZES = listOf("صغير جداً" to 60, "صغير" to 80, "عادي" to 100, "كبير" to 120, "كبير جداً" to 150, "ضخم" to 180)
private val POSITIONS = listOf("أسفل الشاشة" to 4, "عادي" to 12, "أعلى قليلاً" to 20, "منتصف الشاشة" to 35)

fun formatSubtitleDelay(ms: Int): String =
    if (ms == 0) "بدون" else String.format(Locale.US, "%+.2f ث", ms / 1000f).replace(".00", "")

private fun colorName(list: List<Pair<String, Int>>, value: Int) = list.firstOrNull { it.second == value }?.first ?: "مخصص"

/** Level 1 of the customisation tab. */
@Composable
fun SubtitleSettingsMenu(
    appearance: SubtitleAppearance,
    delayMs: Int,
    onOpen: (SubtitleSettingsPage) -> Unit,
    onReset: () -> Unit,
    firstFocus: FocusRequester? = null,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
        item { SubtitlePreview(appearance) }
        items(SubtitleSettingsPage.values().toList()) { page ->
            val value = when (page) {
                SubtitleSettingsPage.TIMING -> formatSubtitleDelay(delayMs)
                SubtitleSettingsPage.SIZE -> "${appearance.size}%"
                SubtitleSettingsPage.TEXT_COLOR -> colorName(TEXT_COLORS, appearance.color)
                SubtitleSettingsPage.BACKGROUND -> if (!appearance.background) "بدون" else "${colorName(BG_COLORS, appearance.backgroundColor)} ${appearance.opacity}%"
                SubtitleSettingsPage.EDGE -> EDGES.firstOrNull { it.second == appearance.edge }?.first ?: ""
                SubtitleSettingsPage.FONT -> if (appearance.bold) "عريض" else "عادي"
                SubtitleSettingsPage.POSITION -> "${appearance.position}%"
            }
            val swatch = when (page) {
                SubtitleSettingsPage.TEXT_COLOR -> appearance.color
                SubtitleSettingsPage.BACKGROUND -> if (appearance.background) appearance.backgroundColor else null
                else -> null
            }
            MenuRow(
                title = page.title,
                value = value,
                swatch = swatch,
                modifier = if (page == SubtitleSettingsPage.TIMING && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
                onClick = { onOpen(page) },
            )
        }
        item { SettingRow("استعادة الإعدادات الافتراضية", false) { onReset() } }
    }
}

/** Level 2: one setting. */
@Composable
fun SubtitleSettingsPageContent(
    page: SubtitleSettingsPage,
    appearance: SubtitleAppearance,
    onAppearance: (SubtitleAppearance) -> Unit,
    delayMs: Int,
    onDelayChange: (Int) -> Unit,
) {
    val first = remember(page) { FocusRequester() }
    LaunchedEffect(page) { runCatching { first.requestFocus() } }
    val f = Modifier.focusRequester(first)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
        if (page != SubtitleSettingsPage.TIMING) item { SubtitlePreview(appearance) }
        when (page) {
            SubtitleSettingsPage.TIMING -> {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(formatSubtitleDelay(delayMs), color = Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        Text(
                            when {
                                delayMs > 0 -> "الترجمة تظهر متأخرة عن الكلام"
                                delayMs < 0 -> "الترجمة تظهر قبل الكلام"
                                else -> "الترجمة على توقيتها الأصلي"
                            },
                            color = SkinDlg.subText, fontSize = 12.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "ظهرت الترجمة قبل الكلام؟ اضغط «تأخير».\nظهرت بعد الكلام؟ اضغط «تقديم».",
                            color = SkinDlg.subText, fontSize = 12.sp, textAlign = TextAlign.Center
                        )
                    }
                }
                item { Label("تقديم الترجمة (تظهر أبكر)") }
                item {
                    StepRow(listOf(-100, -500, -1000, -5000), delayMs, onDelayChange, f)
                }
                item { Label("تأخير الترجمة (تظهر لاحقاً)") }
                item { StepRow(listOf(100, 500, 1000, 5000), delayMs, onDelayChange) }
                item { SettingRow("إعادة التوقيت الأصلي", delayMs == 0) { onDelayChange(0) } }
            }
            SubtitleSettingsPage.SIZE -> {
                items(SIZES.withIndex().toList()) { (i, o) ->
                    SettingRow("${o.first} (${o.second}%)", appearance.size == o.second, if (i == 0) f else Modifier) {
                        onAppearance(appearance.copy(size = o.second))
                    }
                }
                item { Label("ضبط دقيق: ${appearance.size}%") }
                item {
                    Row {
                        SettingRow("−5%", false, Modifier.weight(1f)) { onAppearance(appearance.copy(size = (appearance.size - 5).coerceAtLeast(50))) }
                        SettingRow("+5%", false, Modifier.weight(1f)) { onAppearance(appearance.copy(size = (appearance.size + 5).coerceAtMost(200))) }
                    }
                }
            }
            SubtitleSettingsPage.TEXT_COLOR -> {
                items(TEXT_COLORS.withIndex().toList()) { (i, o) ->
                    SettingRow(o.first, appearance.color == o.second, if (i == 0) f else Modifier, swatch = o.second) {
                        onAppearance(appearance.copy(color = o.second))
                    }
                }
            }
            SubtitleSettingsPage.BACKGROUND -> {
                item {
                    SettingRow("بدون خلفية", !appearance.background, f) { onAppearance(appearance.copy(background = false)) }
                }
                item { Label("لون الخلفية") }
                items(BG_COLORS) { o ->
                    SettingRow(o.first, appearance.background && appearance.backgroundColor == o.second, swatch = o.second) {
                        onAppearance(appearance.copy(background = true, backgroundColor = o.second))
                    }
                }
                item { Label("قوة الخلفية: ${appearance.opacity}%") }
                item {
                    Row {
                        listOf(25, 50, 75, 100).forEach { v ->
                            SettingRow("$v%", appearance.background && appearance.opacity == v, Modifier.weight(1f)) {
                                onAppearance(appearance.copy(background = true, opacity = v))
                            }
                        }
                    }
                }
                item {
                    Row {
                        SettingRow("−10%", false, Modifier.weight(1f)) { onAppearance(appearance.copy(background = true, opacity = (appearance.opacity - 10).coerceAtLeast(10))) }
                        SettingRow("+10%", false, Modifier.weight(1f)) { onAppearance(appearance.copy(background = true, opacity = (appearance.opacity + 10).coerceAtMost(100))) }
                    }
                }
            }
            SubtitleSettingsPage.EDGE -> {
                items(EDGES.withIndex().toList()) { (i, o) ->
                    SettingRow(o.first, appearance.edge == o.second, if (i == 0) f else Modifier) {
                        onAppearance(appearance.copy(edge = o.second))
                    }
                }
                item { Label("لون الحدود") }
                items(listOf("أسود" to android.graphics.Color.BLACK, "رمادي داكن" to 0xFF424242.toInt(), "أبيض" to android.graphics.Color.WHITE)) { o ->
                    SettingRow(o.first, appearance.edgeColor == o.second, swatch = o.second) {
                        onAppearance(appearance.copy(edgeColor = o.second, edge = if (appearance.edge == SubtitleAppearance.EDGE_NONE) SubtitleAppearance.EDGE_OUTLINE else appearance.edge))
                    }
                }
            }
            SubtitleSettingsPage.FONT -> {
                item { SettingRow("عادي", !appearance.bold, f) { onAppearance(appearance.copy(bold = false)) } }
                item { SettingRow("عريض", appearance.bold) { onAppearance(appearance.copy(bold = true)) } }
            }
            SubtitleSettingsPage.POSITION -> {
                items(POSITIONS.withIndex().toList()) { (i, o) ->
                    SettingRow(o.first, appearance.position == o.second, if (i == 0) f else Modifier) {
                        onAppearance(appearance.copy(position = o.second))
                    }
                }
                item { Label("ضبط دقيق: ${appearance.position}%") }
                item {
                    Row {
                        SettingRow("رفع ↑", false, Modifier.weight(1f)) { onAppearance(appearance.copy(position = (appearance.position + 1).coerceAtMost(45))) }
                        SettingRow("خفض ↓", false, Modifier.weight(1f)) { onAppearance(appearance.copy(position = (appearance.position - 1).coerceAtLeast(0))) }
                    }
                }
            }
        }
    }
}

/** Live sample of the current look. */
@Composable
private fun SubtitlePreview(a: SubtitleAppearance) {
    Box(
        Modifier.fillMaxWidth().padding(6.dp).height(64.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF3A4A5A)),
        contentAlignment = Alignment.Center
    ) {
        val shadow = when (a.edge) {
            SubtitleAppearance.EDGE_NONE -> null
            SubtitleAppearance.EDGE_SHADOW -> Shadow(Color(a.edgeColor), Offset(3f, 3f), 4f)
            SubtitleAppearance.EDGE_RAISED -> Shadow(Color(a.edgeColor), Offset(-1.5f, -1.5f), 1f)
            SubtitleAppearance.EDGE_DEPRESSED -> Shadow(Color(a.edgeColor), Offset(1.5f, 1.5f), 1f)
            else -> Shadow(Color(a.edgeColor), Offset.Zero, 6f)
        }
        Text(
            "هذا مثال على شكل الترجمة",
            style = TextStyle(
                color = Color(a.color),
                fontSize = (15f * a.size.coerceIn(50, 200) / 100f).sp,
                fontWeight = if (a.bold) FontWeight.Bold else FontWeight.Normal,
                shadow = shadow,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.background(Color(a.backdropArgb())).padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
}

@Composable
private fun StepRow(steps: List<Int>, delayMs: Int, onDelayChange: (Int) -> Unit, firstModifier: Modifier = Modifier) {
    Row {
        steps.forEachIndexed { i, step ->
            val label = String.format(Locale.US, "%+.1f ث", step / 1000f).replace(".0 ", " ")
            SettingRow(label, false, (if (i == 0) firstModifier else Modifier).weight(1f), center = true) {
                onDelayChange((delayMs + step).coerceIn(-SUBTITLE_DELAY_LIMIT_MS, SUBTITLE_DELAY_LIMIT_MS))
            }
        }
    }
}

@Composable
private fun MenuRow(title: String, value: String, swatch: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier.fillMaxWidth().padding(2.dp).clip(SkinDlg.rowShape)
            .border(if (focused) 2.dp else 0.dp, if (focused) Accent else Color.Transparent, SkinDlg.rowShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = if (focused) Accent else SkinDlg.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (swatch != null) Swatch(swatch)
        Text(value, color = SkinDlg.subText, fontSize = 12.sp, maxLines = 1)
        Icon(Icons.Default.KeyboardArrowLeft, null, tint = if (focused) Accent else SkinDlg.subText, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Swatch(argb: Int) {
    Box(Modifier.size(18.dp).clip(CircleShape).background(Color(argb)).border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape))
}

@Composable
private fun SettingRow(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    swatch: Int? = null,
    center: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier.fillMaxWidth().padding(2.dp).clip(SkinDlg.rowShape)
            .background(if (selected) SelectedBg else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) Accent else Color.Transparent, SkinDlg.rowShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 48.dp).padding(horizontal = if (center) 4.dp else 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.spacedBy(10.dp)
    ) {
        if (swatch != null) Swatch(swatch)
        Text(
            label,
            color = if (selected || focused) Accent else SkinDlg.text,
            fontSize = if (center) 13.sp else 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
            modifier = if (center) Modifier else Modifier.weight(1f)
        )
        if (selected && !center) Icon(Icons.Default.Check, null, tint = Accent, modifier = Modifier.size(18.dp))
    }
}
