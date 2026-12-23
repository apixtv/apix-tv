package com.apix.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class NavEpisode(val number: Int, val title: String, val locked: Boolean = false)
data class NavSeason(val number: Int, val title: String, val episodes: List<NavEpisode>)

/** Series-only episode context for the unified player. Movies / live never set it. */
data class EpisodeNavState(
    val seasons: List<NavSeason>,
    val season: Int,
    val episode: Int,
    val onPlay: (season: Int, episode: Int) -> Unit,
) {
    /** Next playable episode, crossing into the next season when needed. */
    fun next(): Pair<Int, Int>? {
        val ordered = seasons.sortedBy { it.number }.flatMap { s ->
            s.episodes.sortedBy { it.number }.filter { !it.locked }.map { s.number to it.number }
        }
        val i = ordered.indexOf(season to episode)
        return if (i >= 0) ordered.getOrNull(i + 1) else null
    }
}

object EpisodeNavigator {
    private val _state = MutableStateFlow<EpisodeNavState?>(null)
    val state: StateFlow<EpisodeNavState?> = _state
    fun set(value: EpisodeNavState?) { _state.value = value }
    fun clear() { _state.value = null }
}

private val PanelBg: Color get() = com.apix.app.theme.ApixSkin.dialog?.panelColor ?: Color(0xE6111111)
private val PanelBrush: androidx.compose.ui.graphics.Brush get() = com.apix.app.theme.ApixSkin.dialog?.panel ?: androidx.compose.ui.graphics.SolidColor(Color(0xE6111111))
private val Yellow: Color get() = com.apix.app.theme.SkinDlg.accent(Color(0xFFFFC107))
private val DlgText: Color get() = com.apix.app.theme.SkinDlg.text
private val RowIdle: Color get() = com.apix.app.theme.ApixSkin.dialog?.rowBg ?: Color.White.copy(alpha = 0.06f)
private val RowFocus: Color get() = com.apix.app.theme.ApixSkin.dialog?.rowFocus ?: Color.White.copy(alpha = 0.18f)
private val RowActive: Color? get() = com.apix.app.theme.ApixSkin.dialog?.rowActive

@Composable
fun EpisodesDrawer(
    state: EpisodeNavState,
    onSelect: (season: Int, episode: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var shownSeason by remember(state.season) { mutableStateOf(state.season) }
    var seasonMenu by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    val season = state.seasons.firstOrNull { it.number == shownSeason } ?: state.seasons.firstOrNull()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
        ) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(16.dp).fillMaxHeight(0.94f).width(340.dp)
                    .clip(com.apix.app.theme.ApixSkin.dialog?.panelShape ?: RoundedCornerShape(18.dp)).background(PanelBrush)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                    .padding(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PlayerControlButton(icon = Icons.Default.Close, contentDescription = "Close", size = 30) { onDismiss() }
                    Spacer(Modifier.weight(1f))
                    // Season selector: "الموسم N ▼"
                    val src = remember { MutableInteractionSource() }
                    val focused by src.collectIsFocusedAsState()
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .background(if (focused) Color.White.copy(alpha = 0.2f) else (com.apix.app.theme.ApixSkin.dialog?.chip ?: Color.White.copy(alpha = 0.08f)))
                            .border(1.dp, if (focused) Yellow else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable(interactionSource = src, indication = null) { seasonMenu = !seasonMenu }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(if (seasonMenu) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown, null, tint = DlgText)
                        Text("الموسم ${season?.number ?: shownSeason}", color = DlgText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (seasonMenu) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.seasons.size) { i ->
                            val s = state.seasons[i]
                            EpisodeRow(
                                label = s.title.ifBlank { "الموسم ${s.number}" },
                                sub = "${s.episodes.size} حلقة",
                                active = s.number == shownSeason,
                                locked = false,
                                focusRequester = if (s.number == shownSeason) firstFocus else null,
                            ) { shownSeason = s.number; seasonMenu = false }
                        }
                    }
                } else {
                    val listState = rememberLazyListState()
                    val episodes = season?.episodes.orEmpty().sortedBy { it.number }
                    LaunchedEffect(shownSeason) {
                        val idx = if (shownSeason == state.season) episodes.indexOfFirst { it.number == state.episode } else 0
                        if (idx > 0) listState.scrollToItem(idx)
                        delay(120)
                        runCatching { firstFocus.requestFocus() }
                    }
                    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(episodes.size) { i ->
                            val ep = episodes[i]
                            val active = shownSeason == state.season && ep.number == state.episode
                            val focusThis = active || (i == 0 && (shownSeason != state.season || episodes.none { it.number == state.episode }))
                            EpisodeRow(
                                label = "الحلقة ${ep.number}",
                                sub = ep.title.takeIf { it.isNotBlank() && !it.equals("Episode ${ep.number}", true) }.orEmpty(),
                                active = active,
                                locked = ep.locked,
                                focusRequester = if (focusThis) firstFocus else null,
                            ) { if (!ep.locked) onSelect(shownSeason, ep.number) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    label: String,
    sub: String,
    active: Boolean,
    locked: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = com.apix.app.theme.ApixSkin.dialog?.rowShape ?: RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(when {
                active -> RowActive ?: Yellow.copy(alpha = 0.16f)
                focused -> RowFocus
                else -> RowIdle
            })
            .border(if (active || focused) 2.dp else 0.dp, if (active || focused) Yellow else Color.Transparent, shape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clickable(interactionSource = src, indication = null) { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            active -> Icon(Icons.Default.CheckCircle, null, tint = Yellow, modifier = Modifier.size(22.dp))
            locked -> Icon(Icons.Default.Lock, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(20.dp))
            else -> Icon(Icons.Default.PlayCircleOutline, null, tint = com.apix.app.theme.SkinDlg.subText, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(label, color = if (active) Yellow else DlgText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (sub.isNotBlank()) Text(sub, color = com.apix.app.theme.SkinDlg.subText, fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** Full-screen end-of-episode screen: 10s countdown, "play now", and "back to series". */
@Composable
fun NextEpisodeOverlay(
    nextSeason: Int,
    nextEpisode: Int,
    onPlayNow: () -> Unit,
    onBackToSeries: () -> Unit,
) {
    var seconds by remember(nextSeason, nextEpisode) { mutableIntStateOf(10) }
    val nowFocus = remember { FocusRequester() }
    LaunchedEffect(nextSeason, nextEpisode) {
        runCatching { delay(150); nowFocus.requestFocus() }
        while (seconds > 0) { delay(1000); seconds-- }
        onPlayNow()
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        OverlayButton(
            text = "العودة إلى قائمة المسلسل", icon = Icons.Default.ArrowBack, primary = false,
            modifier = Modifier.align(Alignment.TopStart).padding(24.dp), onClick = onBackToSeries,
        )
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(110.dp).border(4.dp, Yellow, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("$seconds", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(18.dp))
            Text(
                "سيتم الانتقال تلقائياً إلى الحلقة التالية بعد $seconds ثوانٍ",
                color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center
            )
            Text("الموسم $nextSeason • الحلقة $nextEpisode", color = Yellow, fontSize = 14.sp)
            Spacer(Modifier.height(22.dp))
            OverlayButton(
                text = "الانتقال الآن", icon = Icons.Default.SkipNext, primary = true,
                modifier = Modifier.focusRequester(nowFocus), onClick = onPlayNow,
            )
        }
    }
}

@Composable
private fun OverlayButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier.clip(shape)
            .background(if (primary) Yellow else Color.White.copy(alpha = if (focused) 0.25f else 0.1f))
            .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
            .clickable(interactionSource = src, indication = null) { onClick() }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (primary) Color.Black else Color.White)
        Spacer(Modifier.width(8.dp))
        Text(text, color = if (primary) Color.Black else Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}
