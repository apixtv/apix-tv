package com.apix.app.ui.Home.Movies.ui.history

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.apix.app.ui.Home.Movies.data.ApixKind
import com.apix.app.ui.Home.Movies.data.WatchHistoryEntry
import com.apix.app.ui.Home.Movies.ui.components.SectionHeader
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold
import com.apix.app.ui.Home.Movies.ui.theme.ApixGray
import com.apix.app.ui.Home.Movies.ui.theme.ApixSurface2

fun WatchHistoryEntry.episodeLabel(): String? =
    if (isEpisode) "الموسم ${season ?: 1} • الحلقة $episode" else null

/**
 * Touch: tap = resume, long-press = options. TV remote: OK = resume, hold OK = options.
 * The OK/Enter key is handled here entirely so a held key never also fires a click.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.historyClicks(
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    keyState: MutableState<Int>, // 0 idle, 1 OK held down, 2 long-press already fired
): Modifier = this
    .onPreviewKeyEvent { ev ->
        val code = ev.nativeKeyEvent.keyCode
        if (code != AndroidKeyEvent.KEYCODE_DPAD_CENTER && code != AndroidKeyEvent.KEYCODE_ENTER &&
            code != AndroidKeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
        when (ev.type) {
            KeyEventType.KeyDown -> {
                if (ev.nativeKeyEvent.repeatCount == 0) keyState.value = 1
                else if (keyState.value == 1) {
                    keyState.value = 2
                    onLongClick()
                }
            }
            KeyEventType.KeyUp -> {
                // Only a press that started on this card counts; a held press already opened options.
                if (keyState.value == 1) onClick()
                keyState.value = 0
            }
        }
        true
    }
    .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick)
    .focusable(interactionSource = interaction)

@Composable
fun ContinueWatchingCard(
    entry: WatchHistoryEntry,
    onResume: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 230.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val keyState = remember { mutableStateOf(0) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "history_scale")
    val border by animateColorAsState(if (focused) ApixGold else Color(0xFF2A2A2A), label = "history_border")
    val item = entry.item
    Column(
        modifier = modifier.width(width)
            .historyClicks(interaction, onResume, onLongPress, keyState)
            .scale(scale),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF202020)).border(if (focused) 3.dp else 1.dp, border, RoundedCornerShape(16.dp)),
        ) {
            val art = item.backdropUrl.ifBlank { item.posterUrl }
            if (art.isNotBlank()) {
                AsyncImage(model = art, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            // Resume button
            Row(
                Modifier.align(Alignment.Center)
                    .background(if (focused) ApixGold else Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("استكمال المشاهدة", color = if (focused) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            entry.episodeLabel()?.let { label ->
                Text(
                    label, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(ApixGold, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            // Watched-progress bar
            entry.progress?.let { p ->
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0.02f, 1f)).background(ApixGold))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = when {
            entry.progress != null -> "شاهدت ${(entry.progress * 100).toInt()}%"
            item.kind == ApixKind.MOVIE || item.isAnimeMovie() -> "فيلم"
            else -> item.subtitle.ifBlank { "مسلسل" }
        }
        Text(sub, color = ApixGray, fontSize = 12.sp, maxLines = 1)
    }
}

/** Options shown on long-press / hold OK. */
@Composable
fun WatchHistoryOptionsDialog(
    entry: WatchHistoryEntry,
    onResume: () -> Unit,
    onOpenDetails: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ApixSurface2,
        title = { Text(entry.item.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                entry.episodeLabel()?.let { Text(it, color = ApixGold) }
                HistoryDialogButton("استكمال المشاهدة", primary = true) { onDismiss(); onResume() }
                HistoryDialogButton("صفحة العمل") { onDismiss(); onOpenDetails() }
                HistoryDialogButton("حذف من سجل المشاهدة", danger = true) { onDismiss(); onRemove() }
            }
        },
        confirmButton = {},
        dismissButton = { HistoryDialogButton("إلغاء", modifier = Modifier.width(120.dp)) { onDismiss() } },
    )
}

@Composable
private fun HistoryDialogButton(
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    primary: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(14.dp),
        color = if (focused) ApixGold else Color(0xFF262626),
        modifier = modifier.border(if (focused) 3.dp else 1.dp, if (focused) ApixGold else Color(0xFF3A3A3A), RoundedCornerShape(14.dp)),
    ) {
        Text(
            text,
            color = when { focused -> Color.Black; danger -> Color(0xFFFF6B6B); primary -> ApixGold; else -> Color.White },
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

/** Home rail "آخر ما تم مشاهدته". Renders nothing when the history is empty. */
@Composable
fun WatchHistoryRail(
    entries: List<WatchHistoryEntry>,
    onResume: (WatchHistoryEntry) -> Unit,
    onOpenDetails: (WatchHistoryEntry) -> Unit,
    onRemove: (WatchHistoryEntry) -> Unit,
    onMore: () -> Unit,
) {
    if (entries.isEmpty()) return
    var options by remember { mutableStateOf<WatchHistoryEntry?>(null) }
    Column {
        SectionHeader("آخر ما تم مشاهدته", onMore = onMore)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(entries.take(15), key = { it.id }) { e ->
                ContinueWatchingCard(e, onResume = { onResume(e) }, onLongPress = { options = e })
            }
        }
    }
    options?.let { e ->
        WatchHistoryOptionsDialog(e, onResume = { onResume(e) }, onOpenDetails = { onOpenDetails(e) },
            onRemove = { onRemove(e) }, onDismiss = { options = null })
    }
}

/** Full "آخر ما تم مشاهدته" page (the "المزيد" button): grid + clear-all trash on the left. */
@Composable
fun WatchHistoryScreen(
    entries: List<WatchHistoryEntry>,
    isTv: Boolean,
    onBack: () -> Unit,
    onResume: (WatchHistoryEntry) -> Unit,
    onOpenDetails: (WatchHistoryEntry) -> Unit,
    onRemove: (WatchHistoryEntry) -> Unit,
    onClearAll: () -> Unit,
) {
    var options by remember { mutableStateOf<WatchHistoryEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // Physical left/right regardless of RTL: trash on the LEFT, back + title on the right.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FocusIconButton(
                    onClick = { if (entries.isNotEmpty()) confirmClear = true },
                    enabled = entries.isNotEmpty(),
                    contentDescription = "حذف السجل كامل",
                ) { tint -> Icon(Icons.Filled.DeleteSweep, "حذف السجل كامل", tint = tint, modifier = Modifier.size(26.dp)) }
                Spacer(Modifier.weight(1f))
                Text("آخر ما تم مشاهدته", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                Spacer(Modifier.width(8.dp))
                FocusIconButton(onClick = onBack, contentDescription = "رجوع") { tint ->
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = tint, modifier = Modifier.size(24.dp).scale(-1f, 1f))
                }
            }
        }
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("سجل المشاهدة فارغ", color = Color.Gray)
            }
        } else {
            LazyVerticalGrid(
                columns = if (isTv) GridCells.Adaptive(240.dp) else GridCells.Fixed(2),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(entries, key = { it.id }) { e ->
                    ContinueWatchingCard(e, onResume = { onResume(e) }, onLongPress = { options = e }, width = if (isTv) 240.dp else 400.dp)
                }
            }
        }
    }
    options?.let { e ->
        WatchHistoryOptionsDialog(e, onResume = { onResume(e) }, onOpenDetails = { onOpenDetails(e) },
            onRemove = { onRemove(e) }, onDismiss = { options = null })
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = ApixSurface2,
            title = { Text("حذف سجل المشاهدة", color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text("سيتم حذف كل الأعمال من سجل المشاهدة على هذا الجهاز.", color = ApixGray) },
            confirmButton = { HistoryDialogButton("حذف الكل", modifier = Modifier.width(130.dp), danger = true) { confirmClear = false; onClearAll() } },
            dismissButton = { HistoryDialogButton("إلغاء", modifier = Modifier.width(110.dp)) { confirmClear = false } },
        )
    }
}

@Composable
private fun FocusIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    enabled: Boolean = true,
    icon: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = CircleShape,
        color = if (focused) ApixGold else Color(0xFF1C1C1C),
        modifier = Modifier.size(48.dp).border(if (focused) 3.dp else 1.dp, if (focused) ApixGold else Color(0xFF3A3A3A), CircleShape),
    ) {
        Box(contentAlignment = Alignment.Center) {
            icon(if (focused) Color.Black else if (enabled) ApixGold else Color.Gray)
        }
    }
}
