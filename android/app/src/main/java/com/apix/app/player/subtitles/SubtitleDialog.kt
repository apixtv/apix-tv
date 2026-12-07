package com.apix.app.player.subtitles

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.apix.app.data.SubtitleTrack
import com.apix.app.ui.theme.Gold
import java.util.Locale

private object SubtitleDialogColors {
    val surface = Color(0xFF111111)
    val header = Color(0xFF0A0A0A)
    val selected = Color(0xFF222222)
    val border = Color(0xFF222222)
    val subText = Color(0xFFAAAAAA)
}

/**
 * Hierarchical In-Place Subtitle Selector:
 * Level 1: Language Groups + Subtitle Off (إيقاف الترجمة) + Track count pills (3 ترجمات ◀)
 * Level 2: In-place animated drill-down into tracks (عربي 1, عربي 2, ...) with source indicators.
 * Tabs: الترجمات | تخصيص (Customization preserved).
 */
@Composable
fun SubtitleDialog(
    tracks: List<SubtitleTrack>,
    activeUrl: String?,
    appearance: SubtitleAppearance,
    onAppearance: (SubtitleAppearance) -> Unit,
    onSelect: (SubtitleTrack?) -> Unit,
    onDismiss: () -> Unit,
    subtitleDelayMs: Int,
    onSubtitleDelayChange: (Int) -> Unit,
    /** "إضافة ترجمة خارجية +": a direct link or an imported file, selected right away. */
    onAddExternal: ((SubtitleTrack) -> Unit)? = null
) {
    var tab by remember { mutableStateOf(0) }
    var selectedLanguage by remember { mutableStateOf<String?>(null) }
    val initialFocus = remember { FocusRequester() }
    val listStateLevel1 = rememberLazyListState()
    val listStateLevel2 = rememberLazyListState()
    val screen = LocalConfiguration.current
    val isTv = (screen.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val portrait = screen.screenHeightDp > screen.screenWidthDp

    // Normalized language grouping: Arabic first, then English, then others.
    val languageGroups = remember(tracks) {
        val map = LinkedHashMap<String, MutableList<SubtitleTrack>>()
        tracks.forEach { track ->
            val key = normalizeLanguageKey(track)
            map.getOrPut(key) { mutableListOf() }.add(track)
        }
        val orderedKeys = map.keys.sortedWith(Comparator { a, b ->
            when {
                a == "ar" -> -1
                b == "ar" -> 1
                a == "en" -> -1
                b == "en" -> 1
                else -> a.compareTo(b)
            }
        })
        orderedKeys.associateWith { map[it].orEmpty() }
    }

    Dialog(
        onDismissRequest = {
            if (selectedLanguage != null) {
                selectedLanguage = null
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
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

        Column(
            Modifier
                .fillMaxWidth(if (portrait) 0.94f else 0.45f)
                .fillMaxHeight(if (isTv) 0.65f else 0.82f)
                .clip(RoundedCornerShape(12.dp))
                .background(SubtitleDialogColors.surface)
                .border(1.dp, SubtitleDialogColors.border, RoundedCornerShape(12.dp))
        ) {
            // Top Bar: Replaced with Back Bar in Level 2, or standard tabs in Level 1 & Customize
            if (tab == 0 && selectedLanguage != null) {
                val langName = languageDisplayName(selectedLanguage!!)
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(SubtitleDialogColors.header)
                        .clickable(interactionSource = interaction, indication = null) { selectedLanguage = null }
                        .focusable(interactionSource = interaction)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = ArrowBackVector,
                        contentDescription = "Back",
                        tint = if (focused) Gold else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = langName,
                        color = if (focused) Gold else Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(SubtitleDialogColors.header)
                        .padding(top = 8.dp)
                ) {
                    listOf("الترجمات", "تخصيص").forEachIndexed { index, name ->
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        Column(
                            Modifier
                                .weight(1f)
                                .then(if (index == 0) Modifier.focusRequester(initialFocus) else Modifier)
                                .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(4.dp))
                                .clickable(interactionSource = interaction, indication = null) {
                                    tab = index
                                    if (index == 1) selectedLanguage = null
                                }
                                .focusable(interactionSource = interaction)
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = name,
                                color = if (tab == index) Gold else Color.Gray,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .width(32.dp)
                                    .height(2.dp)
                                    .background(if (tab == index) Gold else Color.Transparent)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = SubtitleDialogColors.border)

            // Animated In-Place Content Body
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (tab == 1) {
                    // Customization Tab
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(8.dp)
                    ) {
                        item { Text("لون الترجمة", color = Gold, modifier = Modifier.padding(10.dp)) }
                        itemsIndexed(
                            listOf(
                                "أبيض" to android.graphics.Color.WHITE,
                                "أصفر" to android.graphics.Color.YELLOW,
                                "أخضر" to android.graphics.Color.GREEN,
                                "أزرق فاتح" to android.graphics.Color.CYAN
                            )
                        ) { _, option ->
                            ChoiceRow(option.first, appearance.color == option.second) {
                                onAppearance(appearance.copy(color = option.second))
                            }
                        }
                        item {
                            ChoiceRow("خلفية خلف الكتابة", appearance.background) {
                                onAppearance(appearance.copy(background = !appearance.background))
                            }
                        }
                        item { Text("سواد الخلفية: ${appearance.opacity}%", color = Gold, modifier = Modifier.padding(10.dp)) }
                        item {
                            Row {
                                ChoiceRow("−", false, Modifier.weight(1f)) {
                                    onAppearance(appearance.copy(opacity = (appearance.opacity - 10).coerceAtLeast(0)))
                                }
                                ChoiceRow("+", false, Modifier.weight(1f)) {
                                    onAppearance(appearance.copy(opacity = (appearance.opacity + 10).coerceAtMost(100)))
                                }
                            }
                        }
                        item { Text("حجم الترجمة: ${appearance.size}%", color = Gold, modifier = Modifier.padding(10.dp)) }
                        item {
                            Row {
                                ChoiceRow("−", false, Modifier.weight(1f)) {
                                    onAppearance(appearance.copy(size = (appearance.size - 10).coerceAtLeast(50)))
                                }
                                ChoiceRow("+", false, Modifier.weight(1f)) {
                                    onAppearance(appearance.copy(size = (appearance.size + 10).coerceAtMost(200)))
                                }
                            }
                        }
                        item { Text("موضع الترجمة: ${appearance.position}%", color = Gold, modifier = Modifier.padding(10.dp)) }
                        item {
                            Row {
                                ChoiceRow("رفع ↑", false, Modifier.weight(1f)) {
                                    onAppearance(appearance.copy(position = (appearance.position + 2).coerceAtMost(45)))
                                }
                                ChoiceRow("خفض ↓", false, Modifier.weight(1f)) {
                                    onAppearance(appearance.copy(position = (appearance.position - 2).coerceAtLeast(0)))
                                }
                            }
                        }
                        item { Text("تأخير الترجمة: ${subtitleDelayMs}ms", color = Gold, modifier = Modifier.padding(10.dp)) }
                        item {
                            Row {
                                ChoiceRow("−1 ث", false, Modifier.weight(1f)) {
                                    onSubtitleDelayChange((subtitleDelayMs - 1000).coerceAtLeast(-10000))
                                }
                                ChoiceRow("−0.25 ث", false, Modifier.weight(1f)) {
                                    onSubtitleDelayChange((subtitleDelayMs - 250).coerceAtLeast(-10000))
                                }
                                ChoiceRow("+0.25 ث", false, Modifier.weight(1f)) {
                                    onSubtitleDelayChange((subtitleDelayMs + 250).coerceAtMost(10000))
                                }
                                ChoiceRow("+1 ث", false, Modifier.weight(1f)) {
                                    onSubtitleDelayChange((subtitleDelayMs + 1000).coerceAtMost(10000))
                                }
                            }
                        }
                        item { ChoiceRow("إعادة ضبط التأخير", subtitleDelayMs == 0) { onSubtitleDelayChange(0) } }
                        item { ChoiceRow("استعادة الافتراضي", false) { onAppearance(SubtitleAppearance()) } }
                    }
                } else {
                    AnimatedContent(
                        targetState = selectedLanguage,
                        transitionSpec = {
                            if (targetState != null) {
                                (slideInHorizontally(animationSpec = tween(220)) { width -> -width } + fadeIn(tween(220)))
                                    .togetherWith(slideOutHorizontally(animationSpec = tween(220)) { width -> width } + fadeOut(tween(220)))
                            } else {
                                (slideInHorizontally(animationSpec = tween(220)) { width -> width } + fadeIn(tween(220)))
                                    .togetherWith(slideOutHorizontally(animationSpec = tween(220)) { width -> -width } + fadeOut(tween(220)))
                            }
                        },
                        label = "SubtitleViewSwitch"
                    ) { currentLang ->
                        if (currentLang == null) {
                            // Level 1: Main Language List
                            LazyColumn(
                                state = listStateLevel1,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(8.dp)
                            ) {
                                // 0. Add an external subtitle (link / file), above the languages.
                                if (onAddExternal != null) {
                                    item(key = "add_external") { AddExternalSubtitleSection(onAdded = onAddExternal) }
                                }
                                // 1. Option to turn off subtitles at the top
                                item {
                                    TurnOffSubtitleRow(
                                        isSelected = activeUrl == null,
                                        onClick = { onSelect(null) }
                                    )
                                }

                                // 2. Languages grouped
                                itemsIndexed(languageGroups.keys.toList(), key = { _, k -> "lang_$k" }) { _, langKey ->
                                    val langTracks = languageGroups[langKey].orEmpty()
                                    val langTitle = languageDisplayName(langKey)
                                    val countLabel = formatTrackCount(langTracks.size)
                                    LanguageGroupRow(
                                        title = langTitle,
                                        countLabel = countLabel,
                                        isAnyActive = langTracks.any { it.url == activeUrl },
                                        onClick = { selectedLanguage = langKey }
                                    )
                                }
                            }
                        } else {
                            // Level 2: Sub-List for specific language
                            val langTracks = languageGroups[currentLang].orEmpty()
                            val langTitle = languageDisplayName(currentLang)
                            LazyColumn(
                                state = listStateLevel2,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(8.dp)
                            ) {
                                itemsIndexed(langTracks, key = { _, t -> t.url }) { index, track ->
                                    val isSelected = track.url == activeUrl
                                    val trackTitle = "$langTitle ${index + 1}"
                                    val sourceSubtitle = subtitleSourceSubtitle(track)
                                    SubtitleTrackRow(
                                        title = trackTitle,
                                        subtitle = sourceSubtitle,
                                        isSelected = isSelected,
                                        onClick = { onSelect(track) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = SubtitleDialogColors.border)
            ChoiceRow("إغلاق", false) { onDismiss() }
        }
    }
}

/** Level 1: "إيقاف الترجمة" with Close/X icon */
@Composable
private fun TurnOffSubtitleRow(isSelected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) SubtitleDialogColors.selected else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "إيقاف الترجمة",
            color = if (isSelected || focused) Gold else Color.White,
            fontSize = 14.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
        )
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = null,
            tint = if (isSelected || focused) Gold else Color.Gray,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Level 1: Language Group row (e.g. "عربي   3 ترجمات ◀") */
@Composable
private fun LanguageGroupRow(
    title: String,
    countLabel: String,
    isAnyActive: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isAnyActive) SubtitleDialogColors.selected else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = if (isAnyActive || focused) Gold else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF222222))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = countLabel,
                    color = if (focused) Gold else SubtitleDialogColors.subText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Icon(
                imageVector = ChevronLeftVector,
                contentDescription = null,
                tint = if (focused) Gold else SubtitleDialogColors.subText,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Level 2: Individual Subtitle Track row with checkmark and source subtitle */
@Composable
private fun SubtitleTrackRow(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp, horizontal = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) SubtitleDialogColors.selected else Color.Transparent)
            .border(
                width = if (isSelected || focused) 2.dp else 1.dp,
                color = if (isSelected || focused) Gold else SubtitleDialogColors.border,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Gold,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
        } else {
            Spacer(Modifier.width(4.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (isSelected || focused) Gold else Color.White,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = SubtitleDialogColors.subText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) SubtitleDialogColors.selected else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) Gold else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected || focused) Gold else Color.White,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(Icons.Default.Check, null, tint = Gold, modifier = Modifier.size(18.dp))
        }
    }
}

private fun normalizeLanguageKey(track: SubtitleTrack): String {
    val lang = track.language.trim().lowercase(Locale.ROOT).substringBefore('-')
    val label = track.label.trim().lowercase(Locale.ROOT)
    return when {
        lang in setOf("ar", "ara", "arb") || label.contains("عرب") || label.contains("arab") -> "ar"
        lang in setOf("en", "eng") || label.contains("eng") || label.contains("إنجليز") || label.contains("انكليز") -> "en"
        lang in setOf("fr", "fra", "fre") -> "fr"
        lang in setOf("es", "spa") -> "es"
        lang in setOf("de", "ger", "deu") -> "de"
        lang in setOf("tr", "tur") -> "tr"
        lang in setOf("it", "ita") -> "it"
        lang in setOf("ru", "rus") -> "ru"
        lang.isNotBlank() && lang != "und" -> lang
        else -> "other"
    }
}

private fun languageDisplayName(key: String): String {
    return when (key) {
        "ar" -> "عربي"
        "en" -> "إنجليزي"
        "fr" -> "فرنسي"
        "es" -> "إسباني"
        "de" -> "ألماني"
        "tr" -> "تركي"
        "it" -> "إيطالي"
        "ru" -> "روسي"
        else -> "ترجمة إضافية"
    }
}

private fun formatTrackCount(count: Int): String {
    return when (count) {
        1 -> "ترجمة واحدة"
        2 -> "ترجمتان"
        in 3..10 -> "$count ترجمات"
        else -> "$count ترجمة"
    }
}

private fun subtitleSourceSubtitle(track: SubtitleTrack): String {
    val src = track.source.trim().lowercase(Locale.ROOT)
    val base = when {
        src == "user" -> return track.label.ifBlank { "ترجمة مضافة" }
        src == "embedded" || track.url.startsWith("embedded:") -> "مصدر رئيسي"
        src == "external" || track.url.contains("workers.dev") || track.url.contains("stremio") -> "مصدر خارجي"
        src == "internal" || track.url.contains("subtitles.vidy") || track.url.contains("vixsrc") -> "مصدر داخلي"
        else -> if (track.url.startsWith("http")) "مصدر داخلي" else "مصدر رئيسي"
    }
    val extra = track.label.trim()
    return when {
        extra.contains("ترجمة:") || extra.contains("WEB") || extra.contains("أصلية") -> extra
        extra.isNotBlank() && !extra.equals("عربي", true) && !extra.equals("انكليزي", true) && !extra.equals("ترجمة", true) && !extra.equals("Auto", true) -> "$base - $extra"
        else -> base
    }
}

private val ChevronLeftVector: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder(
        name = "ChevronLeft",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M15.41 7.41L14 6l-6 6 6 6 1.41-1.41L10.83 12z"
            ).toNodes(),
            fill = androidx.compose.ui.graphics.SolidColor(Color.White)
        )
    }.build()
}

private val ArrowBackVector: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder(
        name = "ArrowBack",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"
            ).toNodes(),
            fill = androidx.compose.ui.graphics.SolidColor(Color.White)
        )
    }.build()
}
