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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.focusRequester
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
internal fun Modifier.historyClicks(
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
    width: androidx.compose.ui.unit.Dp? = 300.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val keyState = remember { mutableStateOf(0) }
    val scale by animateFloatAsState(1f, label = "history_scale")
    val border by animateColorAsState(
        if (focused) ApixGold else Color.White.copy(alpha = 0.10f), label = "history_border",
    )
    val item = entry.item
    val shape = RoundedCornerShape(22.dp)
    val sub = when {
        entry.isEpisode -> "S${entry.season ?: 1} • E${entry.episode}"
        item.kind == ApixKind.MOVIE || item.isAnimeMovie() -> "فيلم"
        else -> item.subtitle.ifBlank { "مسلسل" }
    }
    // Glass card: thumbnail on the left, title / episode / progress, round play button on the right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier
                .then(if (width != null) Modifier.width(width) else Modifier)
                .height(104.dp)
                .historyClicks(interaction, onResume, onLongPress, keyState)
                .scale(scale)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.06f)),
                    ),
                )
                .border(if (focused) 2.5.dp else 1.dp, border, shape)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.fillMaxHeight().aspectRatio(1.25f).clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E1E))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
            ) {
                val art = item.posterUrl.ifBlank { item.backdropUrl }
                if (art.isNotBlank()) {
                    AsyncImage(model = art, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    item.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                Spacer(Modifier.height(10.dp))
                val p = (entry.progress ?: 0f).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.12f)),
                ) {
                    if (p > 0f) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(p.coerceAtLeast(0.03f)).clip(RoundedCornerShape(50))
                                .background(Brush.horizontalGradient(listOf(Color(0xFFB8860B), ApixGold))),
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(if (focused) ApixGold else Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, "استكمال المشاهدة", tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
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
    // The dialog opens while OK is still held (hold-to-open on the TV remote). When the
    // remote button is released, that KeyUp lands on the dialog's focused first button
    // («استكمال المشاهدة») and used to start playback a split second later. Only an OK
    // press that STARTS inside the dialog may click anything.
    var armed by remember { mutableStateOf(false) }
    AlertDialog(
        modifier = Modifier.onPreviewKeyEvent { ev ->
            val code = ev.nativeKeyEvent.keyCode
            val ok = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER ||
                code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
            if (!ok) return@onPreviewKeyEvent false
            when (ev.type) {
                KeyEventType.KeyDown -> if (!armed && ev.nativeKeyEvent.repeatCount > 0) true else { armed = true; false }
                KeyEventType.KeyUp -> !armed
                else -> false
            }
        },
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
internal fun HistoryDialogButton(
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
    /** TV: the slider sends D-pad DOWN here; DOWN from here goes to the first card. */
    moreFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    if (entries.isEmpty()) return
    var options by remember { mutableStateOf<WatchHistoryEntry?>(null) }
    val firstCard = remember { androidx.compose.ui.focus.FocusRequester() }
    Column {
        SectionHeader("آخر ما تم مشاهدته", onMore = onMore, moreFocusRequester = moreFocusRequester,
            moreDown = if (moreFocusRequester != null) firstCard else null)
        val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
        val cardW = if (screenW < 600) (screenW - 56).dp else 360.dp
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(entries.take(15), key = { _, it -> it.id }) { i, e ->
                ContinueWatchingCard(
                    e, onResume = { onResume(e) }, onLongPress = { options = e }, width = cardW,
                    modifier = if (i == 0 && moreFocusRequester != null) Modifier.focusRequester(firstCard) else Modifier,
                )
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
    /** App state for the theme's data (posters, kinds); the theme is used only when given. */
    state: com.apix.app.ui.Home.Movies.data.ApixUiState? = null,
) {
    var options by remember { mutableStateOf<WatchHistoryEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val themed = com.apix.app.theme.themeFor("history").takeIf { state != null }
    if (themed != null && state != null) {
        // The theme draws the page; the options sheet and the clear confirmation stay native.
        val byId = { id: String -> entries.firstOrNull { it.id == id } }
        val items = com.apix.app.ui.Home.Movies.ui.themed.MoviesThemeData.history(entries, state, limit = 500)
        com.apix.app.theme.ThemedAppScreen(themed, "history", mapOf("movies" to mapOf(
            "title" to "آخر ما تم مشاهدته",
            "history" to items, "historyCount" to items.size, "hasHistory" to items.isNotEmpty(), "historyEmpty" to items.isEmpty(),
            "historyEmptyText" to "سجل المشاهدة فارغ", "confirmClear" to confirmClear,
        )), mapOf(
            "navigation.back" to com.apix.app.theme.themeAct { onBack() },
            "media.open" to com.apix.app.theme.themeAct { a -> byId(a["id"]?.toString().orEmpty())?.let(onOpenDetails) },
            "media.play" to com.apix.app.theme.themeAct { a -> byId(a["id"]?.toString().orEmpty())?.let(onResume) },
            "media.resumeHistory" to com.apix.app.theme.themeAct { a -> byId(a["id"]?.toString().orEmpty())?.let(onResume) },
            "media.removeHistory" to com.apix.app.theme.themeAct { a -> byId(a["id"]?.toString().orEmpty())?.let(onRemove) },
            "media.historyOptions" to com.apix.app.theme.themeAct { a -> options = byId(a["id"]?.toString().orEmpty()) },
            "media.clearHistory" to com.apix.app.theme.themeAct { if (entries.isNotEmpty()) confirmClear = true },
        ))
    } else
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
                columns = if (isTv) GridCells.Adaptive(380.dp) else GridCells.Adaptive(340.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(entries, key = { it.id }) { e ->
                    ContinueWatchingCard(e, onResume = { onResume(e) }, onLongPress = { options = e }, modifier = Modifier.fillMaxWidth(), width = null)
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
internal fun FocusIconButton(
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
