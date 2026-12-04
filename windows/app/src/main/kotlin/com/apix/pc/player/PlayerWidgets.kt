@file:Suppress("DEPRECATION")
package com.apix.pc.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.pc.data.AudioSourceOption
import com.apix.pc.data.Channel
import com.apix.pc.data.FallbackServer
import com.apix.pc.data.ServerOption
import com.apix.pc.ui.theme.Gold

/*
 * Desktop port of the Android player widgets (android/.../ui/screens/PlayerScreen.kt):
 * the same outline icons, control button, server / fallback / audio-source / speed dialogs,
 * channels drawer and cinematic progress bar, with identical sizes, colours and wording.
 * The desktop build uses the Android TV look (the PC is treated like a TV screen).
 */

@Composable
internal fun isSystemInTvMode(): Boolean = true

/** In-window replacement for Android's Dialog: scrim, centred content, Esc / outside click closes. */
@Composable
internal fun ApixOverlayDialog(onDismissRequest: () -> Unit, scrim: Boolean = true, content: @Composable () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        Modifier.fillMaxSize()
            .then(if (scrim) Modifier.background(Color.Black.copy(alpha = 0.55f)) else Modifier)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismissRequest() }
            .focusRequester(focus)
            .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onDismissRequest(); true } else false }
            .focusable(),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) { content() }
    }
}

// ===== Custom Outline Icons =====

internal val PlayOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlayOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(8f, 6f); lineTo(8f, 18f); lineTo(18f, 12f); close()
        }
    }.build()
}

internal val PauseOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PauseOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(6f, 7f); arcTo(2f, 2f, 0f, false, true, 10f, 7f); lineTo(10f, 17f); arcTo(2f, 2f, 0f, false, true, 6f, 17f); close()
            moveTo(14f, 7f); arcTo(2f, 2f, 0f, false, true, 18f, 7f); lineTo(18f, 17f); arcTo(2f, 2f, 0f, false, true, 14f, 17f); close()
        }
    }.build()
}

internal val ForwardOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ForwardOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(9f, 7f); lineTo(14f, 12f); lineTo(9f, 17f)
            moveTo(15f, 7f); lineTo(20f, 12f); lineTo(15f, 17f)
        }
    }.build()
}

internal val RewindOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "RewindOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(15f, 7f); lineTo(10f, 12f); lineTo(15f, 17f)
            moveTo(9f, 7f); lineTo(4f, 12f); lineTo(9f, 17f)
        }
    }.build()
}

internal val SettingsOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SettingsOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(19.14f, 12.94f)
            curveTo(19.18f, 12.63f, 19.2f, 12.31f, 19.2f, 12f)
            curveTo(19.2f, 11.69f, 19.18f, 11.37f, 19.14f, 11.06f)
            lineTo(21.17f, 9.48f)
            curveTo(21.35f, 9.34f, 21.4f, 9.07f, 21.29f, 8.87f)
            lineTo(19.37f, 5.55f)
            curveTo(19.25f, 5.33f, 19f, 5.26f, 18.78f, 5.33f)
            lineTo(16.39f, 6.29f)
            curveTo(15.89f, 5.91f, 15.36f, 5.59f, 14.77f, 5.35f)
            lineTo(14.41f, 2.81f)
            curveTo(14.37f, 2.57f, 14.17f, 2.4f, 13.93f, 2.4f)
            lineTo(10.09f, 2.4f)
            curveTo(9.85f, 2.4f, 9.66f, 2.57f, 9.62f, 2.81f)
            lineTo(9.26f, 5.35f)
            curveTo(8.67f, 5.59f, 8.13f, 5.92f, 7.64f, 6.29f)
            lineTo(5.25f, 5.33f)
            curveTo(5.03f, 5.25f, 4.78f, 5.33f, 4.66f, 5.55f)
            lineTo(2.74f, 8.87f)
            curveTo(2.62f, 9.08f, 2.66f, 9.34f, 2.86f, 9.48f)
            lineTo(4.89f, 11.06f)
            curveTo(4.85f, 11.37f, 4.81f, 11.69f, 4.81f, 12f)
            curveTo(4.81f, 12.31f, 4.83f, 12.63f, 4.87f, 12.94f)
            lineTo(2.84f, 14.52f)
            curveTo(2.66f, 14.66f, 2.61f, 14.93f, 2.73f, 15.13f)
            lineTo(4.65f, 18.45f)
            curveTo(4.77f, 18.67f, 5.02f, 18.74f, 5.24f, 18.67f)
            lineTo(7.63f, 17.71f)
            curveTo(8.13f, 18.09f, 8.66f, 18.41f, 9.25f, 18.65f)
            lineTo(9.61f, 21.19f)
            curveTo(9.66f, 21.43f, 9.85f, 21.6f, 10.09f, 21.6f)
            lineTo(13.93f, 21.6f)
            curveTo(14.17f, 21.6f, 14.37f, 21.43f, 14.4f, 21.19f)
            lineTo(14.76f, 18.65f)
            curveTo(15.35f, 18.41f, 15.89f, 18.09f, 16.38f, 17.71f)
            lineTo(18.77f, 18.67f)
            curveTo(18.99f, 18.75f, 19.24f, 18.67f, 19.36f, 18.45f)
            lineTo(21.28f, 15.13f)
            curveTo(21.4f, 14.91f, 21.35f, 14.66f, 21.16f, 14.52f)
            lineTo(19.14f, 12.94f)
            close()
            moveTo(12f, 15.6f)
            curveTo(10.02f, 15.6f, 8.4f, 13.98f, 8.4f, 12f)
            curveTo(8.4f, 10.02f, 10.02f, 8.4f, 12f, 8.4f)
            curveTo(13.98f, 8.4f, 15.6f, 10.02f, 15.6f, 12f)
            curveTo(15.6f, 13.98f, 13.98f, 15.6f, 12f, 15.6f)
            close()
        }
    }.build()
}

internal val PipOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PipOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(9f, 19f); lineTo(5f, 19f); arcTo(2f, 2f, 0f, false, true, 3f, 17f)
            lineTo(3f, 7f); arcTo(2f, 2f, 0f, false, true, 5f, 5f)
            lineTo(19f, 5f); arcTo(2f, 2f, 0f, false, true, 21f, 7f); lineTo(21f, 10f)
            moveTo(13f, 13f); lineTo(19f, 13f); arcTo(2f, 2f, 0f, false, true, 21f, 15f)
            lineTo(21f, 17f); arcTo(2f, 2f, 0f, false, true, 19f, 19f)
            lineTo(13f, 19f); arcTo(2f, 2f, 0f, false, true, 11f, 17f)
            lineTo(11f, 15f); arcTo(2f, 2f, 0f, false, true, 13f, 13f); close()
        }
    }.build()
}

internal val ResizeOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ResizeOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(15f, 3f); lineTo(21f, 3f); lineTo(21f, 9f)
            moveTo(9f, 21f); lineTo(3f, 21f); lineTo(3f, 15f)
            moveTo(21f, 3f); lineTo(14f, 10f)
            moveTo(3f, 21f); lineTo(10f, 14f)
        }
    }.build()
}

internal val CastOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CastOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(2f, 16.1f); arcTo(5f, 5f, 0f, false, true, 5.9f, 20f)
            moveTo(2f, 12.05f); arcTo(9f, 9f, 0f, false, true, 9.95f, 20f)
            moveTo(2f, 8f); arcTo(13f, 13f, 0f, false, true, 14f, 20f)
            moveTo(2f, 20f); lineTo(2.01f, 20f)
            moveTo(20f, 4f); lineTo(4f, 4f)
            moveTo(20f, 4f); lineTo(20f, 20f); lineTo(14f, 20f)
        }
    }.build()
}

internal val CellTowerOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CellTowerOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(7.05f, 16.95f); arcTo(7f, 7f, 0f, false, true, 7.05f, 7.05f)
            moveTo(4.22f, 19.78f); arcTo(11f, 11f, 0f, false, true, 4.22f, 4.22f)
            moveTo(16.95f, 7.05f); arcTo(7f, 7f, 0f, false, true, 16.95f, 16.95f)
            moveTo(19.78f, 4.22f); arcTo(11f, 11f, 0f, false, true, 19.78f, 19.78f)
            moveTo(10.5f, 11f); lineTo(8f, 22f)
            moveTo(13.5f, 11f); lineTo(16f, 22f)
            moveTo(9f, 18f); lineTo(15f, 18f)
            moveTo(12f, 10f); arcTo(2f, 2f, 0f, true, true, 12.01f, 10f); close()
        }
    }.build()
}

internal val BackOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "BackOutline", defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Transparent),
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(19f, 12f); lineTo(5f, 12f)
            moveTo(12f, 19f); lineTo(5f, 12f); lineTo(12f, 5f)
        }
    }.build()
}

// ===== Main Player Screen =====


// ===== Fallback Server Selection Dialog =====
@Composable
fun FallbackServerSelectionDialog(
    servers: List<FallbackServer>,
    currentUrl: String,
    primaryUrl: String,
    onSelectPrimary: () -> Unit,
    onSelect: (Int, FallbackServer) -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = isSystemInTvMode()
    ApixOverlayDialog(onDismissRequest = onDismiss) {
        Box(modifier = Modifier
            .fillMaxWidth(0.5f)
            .fillMaxHeight(if (isTv) 0.6f else 0.85f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF111111))
            .border(if (isTv) 2.dp else 0.dp, Color.White.copy(0.2f), RoundedCornerShape(12.dp))) {
            Column(Modifier.fillMaxSize()) {
                Text("اختر السيرفر", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                HorizontalDivider(color = Color(0xFF222222))
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(8.dp)) {
                    if (servers.none { it.url == primaryUrl }) item {
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val isActive = currentUrl == primaryUrl
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isTv && isFocused) Color.White.copy(0.1f) else if (isActive) Color(0xFF2A2A2A) else Color.Transparent)
                                .then(if (isTv && isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable(interactionSource = interactionSource, indication = null) { onSelectPrimary() }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("السيرفر الأساسي", color = if (isActive || isFocused) Gold else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (isActive) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                    itemsIndexed(servers) { idx, server ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val isActive = server.url == currentUrl
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isTv && isFocused) Color.White.copy(0.1f) else if (isActive) Color(0xFF2A2A2A) else Color.Transparent)
                                .then(if (isTv && isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable(interactionSource = interactionSource, indication = null) { onSelect(idx, server) }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(server.name ?: "سيرفر بديل ${idx + 1}", color = if (isActive || isFocused) Gold else Color.White, fontSize = 14.sp)
                            if (isActive) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFF222222))
                Box(Modifier
                    .fillMaxWidth()
                    .clickable { onDismiss() }
                    .padding(12.dp), contentAlignment = Alignment.Center) {
                    Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ===== Server Selection Dialog =====
@Composable
fun ServerSelectionDialog(servers: List<ServerOption>, currentUrl: String, onSelect: (ServerOption) -> Unit, onDismiss: () -> Unit) {
    val isTv = isSystemInTvMode()
    ApixOverlayDialog(onDismissRequest = onDismiss) {
        Box(modifier = Modifier
            .fillMaxWidth(0.45f)
            .fillMaxHeight(if (isTv) 0.5f else 0.85f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF111111))
            .border(if (isTv) 2.dp else 0.dp, Color.White.copy(0.2f), RoundedCornerShape(12.dp))) {
            Column(Modifier.fillMaxSize()) {
                Text("اختر السيرفر", color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                HorizontalDivider(color = Color(0xFF222222))
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(8.dp)) {
                    itemsIndexed(servers) { _, server ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val isActive = server.url == currentUrl
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isTv && isFocused) Color.White.copy(0.1f) else if (isActive) Color(0xFF2A2A2A) else Color.Transparent)
                                .then(if (isTv && isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable(interactionSource = interactionSource, indication = null) { onSelect(server) }
                                .focusable(interactionSource = interactionSource)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(server.name ?: "Server", color = if (isActive || isFocused) Gold else Color.White, fontSize = 14.sp)
                            if (isActive) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFF222222))
                Box(Modifier
                    .fillMaxWidth()
                    .clickable { onDismiss() }
                    .padding(12.dp), contentAlignment = Alignment.Center) { Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ===== Audio Source Dialog =====
@Composable
fun AudioSourceDialog(
    sources: List<AudioSourceOption>,
    onSelect: (AudioSourceOption) -> Unit,
    onOpenSpeedSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = isSystemInTvMode()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("مصدر صوت", "إعدادات")

    ApixOverlayDialog(onDismissRequest = onDismiss) {
        Box(modifier = Modifier
            .fillMaxWidth(0.45f)
            .fillMaxHeight(if (isTv) 0.55f else 0.85f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF111111))
            .border(if (isTv) 2.dp else 0.dp, Color.White.copy(0.2f), RoundedCornerShape(12.dp))) {
            Column(Modifier.fillMaxSize()) {

                // ── تبويبات مماثلة لقائمة الجودة ──
                Row(modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0A0A0A))
                    .padding(top = 8.dp)) {
                    tabs.forEachIndexed { index, title ->
                        val isActive = selectedTab == index
                        val tabInteraction = remember { MutableInteractionSource() }
                        val tabFocused by tabInteraction.collectIsFocusedAsState()
                        Column(modifier = Modifier
                            .weight(1f)
                            .clickable(interactionSource = tabInteraction, indication = null) {
                                if (index == 1) onOpenSpeedSettings() else selectedTab = index
                            }
                            .focusable(interactionSource = tabInteraction)
                            .then(if (tabFocused) Modifier.border(2.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                            .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = title, color = if (isActive) Gold else Color(0xFF888888), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (isActive) { Spacer(Modifier.height(6.dp)); Box(Modifier.width(32.dp).height(2.dp).background(Gold, RoundedCornerShape(1.dp))) }
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFF222222))

                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(8.dp)) {
                    itemsIndexed(sources) { _, source ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        Row(modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isTv && isFocused) Color.White.copy(0.1f) else Color.Transparent)
                            .then(if (isTv && isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                            .clickable(interactionSource = interactionSource, indication = null) { onSelect(source) }
                            .focusable(interactionSource = interactionSource)
                            .padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Icon(Icons.Default.Audiotrack, null, tint = Gold, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(source.name ?: "Audio", color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFF222222))
                Box(Modifier
                    .fillMaxWidth()
                    .clickable { onDismiss() }
                    .padding(12.dp), contentAlignment = Alignment.Center) { Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ===== Audio Speed Settings Dialog =====
@Composable
fun AudioSpeedDialog(
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val isTv = isSystemInTvMode()
    val minSpeed = 0.25f
    val maxSpeed = 3.0f
    val stepSize = 0.05f
    var sliderValue by remember { mutableStateOf(currentSpeed.coerceIn(minSpeed, maxSpeed)) }

    fun applySpeed(v: Float) {
        val clamped = (kotlin.math.round(v / stepSize) * stepSize).coerceIn(minSpeed, maxSpeed)
        sliderValue = clamped
        onSpeedChange(clamped)
    }

    val sliderFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { try { sliderFocus.requestFocus() } catch (_: Throwable) {} }

    ApixOverlayDialog(onDismissRequest = onDismiss) {
        Box(modifier = Modifier
            .fillMaxWidth(if (isTv) 0.5f else 0.7f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF111111))
            .border(if (isTv) 2.dp else 0.dp, Color.White.copy(0.2f), RoundedCornerShape(12.dp))) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "سرعة مصدر الصوت",
                    color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(16.dp)
                )
                HorizontalDivider(color = Color(0xFF222222))

                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    // القيمة الحالية بشكل كبير وواضح
                    Text(
                        "${String.format(java.util.Locale.US, "%.2f", sliderValue)}x",
                        color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )

                    Spacer(Modifier.height(20.dp))

                    // ── شريط السحب الدقيق + دعم الريموت (يمين/يسار) ──
                    Slider(
                        value = sliderValue,
                        onValueChange = { applySpeed(it) },
                        valueRange = minSpeed..maxSpeed,
                        steps = ((maxSpeed - minSpeed) / stepSize).toInt() - 1,
                        colors = SliderDefaults.colors(
                            thumbColor = Gold,
                            activeTrackColor = Gold,
                            inactiveTrackColor = Color(0x44FFFFFF)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(sliderFocus)
                            .focusable()
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.key) {
                                        Key.DirectionRight -> { applySpeed(sliderValue + stepSize); true }
                                        Key.DirectionLeft -> { applySpeed(sliderValue - stepSize); true }
                                        Key.Enter -> { applySpeed(1.0f); true }
                                        else -> false
                                    }
                                } else false
                            }
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${minSpeed}x", color = Color(0xFF888888), fontSize = 11.sp)
                        if (isTv) Text("◀ الريموت يغيّر السرعة ▶", color = Color(0xFF666666), fontSize = 10.sp)
                        Text("${maxSpeed}x", color = Color(0xFF888888), fontSize = 11.sp)
                    }

                    Spacer(Modifier.height(20.dp))

                    // إعادة الضبط الطبيعي
                    val resetInteraction = remember { MutableInteractionSource() }
                    val resetFocused by resetInteraction.collectIsFocusedAsState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (isTv && resetFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                                else Modifier
                            )
                            .clickable(interactionSource = resetInteraction, indication = null) {
                                applySpeed(1.0f)
                            }
                            .focusable(interactionSource = resetInteraction)
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("إعادة الضبط الطبيعي (1x)", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                    }
                }

                HorizontalDivider(color = Color(0xFF222222))
                val closeInteraction = remember { MutableInteractionSource() }
                val closeFocused by closeInteraction.collectIsFocusedAsState()
                Box(Modifier
                    .fillMaxWidth()
                    .then(if (isTv && closeFocused) Modifier.border(1.5.dp, Gold, RoundedCornerShape(4.dp)) else Modifier)
                    .clickable(interactionSource = closeInteraction, indication = null) { onDismiss() }
                    .focusable(interactionSource = closeInteraction)
                    .padding(12.dp), contentAlignment = Alignment.Center) {
                    Text("إغلاق", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ===== Track Selection Dialog =====

@Composable
fun PlayerControlButton(icon: ImageVector, contentDescription: String, size: Int = 44, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val isTv = isSystemInTvMode()
    val isHighlighted = isFocused || isPressed
    val scale by animateFloatAsState(if (isHighlighted) 1.2f else 1f, label = "playerBtnScale")
    Box(modifier = Modifier
        .size(size.dp)
        .scale(scale)
        .then(if (isTv && isFocused) Modifier.border(3.dp, Color.White, CircleShape) else if (isFocused) Modifier.border(2.dp, Gold, CircleShape) else Modifier)
        .clip(CircleShape)
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester).focusable(interactionSource = interactionSource) else Modifier.focusable(interactionSource = interactionSource)), contentAlignment = Alignment.Center) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size((size * 0.65f).dp))
    }
}

internal fun formatPlayerTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) String.format("%d:%02d:%02d", hours, minutes, seconds) else String.format("%02d:%02d", minutes, seconds)
}


@Composable
fun ChannelsDrawer(
    channels: List<Channel>,
    currentId: String?,
    onSelect: (Channel) -> Unit,
    onDismiss: () -> Unit
) {
    // A Dialog is its own window: the D-pad focus stays trapped inside the drawer
    // until it is closed (X / Back) or a channel is chosen.
    ApixOverlayDialog(onDismissRequest = onDismiss, scrim = false) {
    val firstFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    Box(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.25f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
    ) {
        Column(
            Modifier.align(Alignment.CenterEnd)
                .padding(16.dp)
                .fillMaxHeight(0.92f)
                .width(300.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                .background(androidx.compose.ui.graphics.Color(0xCC111111))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PlayerControlButton(icon = Icons.Default.Close, contentDescription = "Close", size = 30) { onDismiss() }
                Spacer(Modifier.weight(1f))
                Text("القنوات", color = androidx.compose.ui.graphics.Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(Unit) {
                val idx = channels.indexOfFirst { it.id == currentId }
                if (idx > 0) listState.scrollToItem(idx)
                kotlinx.coroutines.delay(120)
                runCatching { firstFocus.requestFocus() }
            }
            androidx.compose.foundation.lazy.LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(channels.size) { i ->
                    val ch = channels[i]
                    val active = ch.id == currentId
                    val src = remember { MutableInteractionSource() }
                    val focused by src.collectIsFocusedAsState()
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    active -> Gold.copy(alpha = 0.28f)
                                    focused -> androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f)
                                    else -> androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f)
                                }
                            )
                            .border(if (active || focused) 1.5.dp else 0.dp, if (active || focused) Gold else androidx.compose.ui.graphics.Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .then(if (active || (currentId == null && i == 0) || (channels.none { it.id == currentId } && i == 0)) Modifier.focusRequester(firstFocus) else Modifier)
                            .clickable(interactionSource = src, indication = null) { onSelect(ch) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        coil3.compose.AsyncImage(
                            model = ch.imageUrl, contentDescription = null,
                            modifier = Modifier.size(52.dp, 36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(ch.name, color = androidx.compose.ui.graphics.Color.White, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        if (active) Icon(Icons.Default.CheckCircle, null, tint = Gold, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
}

@Composable
fun CinematicProgressBar(
    position: Long,
    bufferedPosition: Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedProgress = if (duration > 0) (bufferedPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val displayProgress = if (isDragging) dragProgress else progress

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(duration) {
                detectTapGestures { offset ->
                    if (duration > 0 && size.width > 0) {
                        val newProgress = (offset.x / size.width).coerceIn(0f, 1f)
                        onSeek((newProgress * duration).toLong())
                    }
                }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        if (size.width > 0) {
                            dragProgress = (offset.x / size.width).coerceIn(0f, 1f)
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        if (duration > 0) {
                            onSeek((dragProgress * duration).toLong())
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                        }
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val totalWidth = maxWidth

        // Background track (3.5dp height with rounded corners)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.2f))
        )

        // Buffered track (3.5dp height with Color.White.copy(alpha = 0.35f))
        if (bufferedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(bufferedProgress)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.35f))
            )
        }

        // Active played track (3.5dp height with Color(0xFFE50914))
        if (displayProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(displayProgress)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFFE50914))
            )
        }

        // Circular thumb (12dp CircleShape pure white)
        val thumbOffset = (totalWidth - 12.dp) * displayProgress
        Box(
            modifier = Modifier
                .offset(x = thumbOffset.coerceAtLeast(0.dp))
                .size(12.dp)
                .shadow(3.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

