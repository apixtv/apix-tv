package com.apix.app.ui.screens

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * iOS-style volume (right half) and brightness (left half) for the player.
 *
 * Phones/tablets: invisible strips — swipe up/down on the right side for volume, on the left for
 * brightness. A slim glass capsule appears while the value changes and fades out right after.
 * TV: no touch strips; the capsule appears only when the remote actually sends volume or
 * brightness keys (the system still applies the change itself).
 */
@Stable
class PlayerLevelState(private val context: Context, private val activity: Activity?) {
    var volume by mutableFloatStateOf(0f); private set
    var brightness by mutableFloatStateOf(0.5f); private set
    var showing by mutableStateOf<String?>(null); private set
    var lastChange by mutableLongStateOf(0L); private set
    private var touchedBrightness = false
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun maxVolume() = (audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)

    fun readVolume() {
        val a = audio ?: return
        volume = a.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume()
    }

    fun readBrightness() {
        val w = activity?.window?.attributes?.screenBrightness ?: -1f
        brightness = if (w >= 0f) w else runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.5f).coerceIn(0f, 1f)
    }

    private fun pulse(kind: String) { showing = kind; lastChange = System.currentTimeMillis() }

    fun begin(kind: String) { if (kind == "volume") readVolume() else readBrightness() }

    fun change(kind: String, delta: Float) {
        if (kind == "volume") {
            val a = audio ?: return
            volume = (volume + delta).coerceIn(0f, 1f)
            val idx = Math.round(volume * maxVolume())
            if (idx != a.getStreamVolume(AudioManager.STREAM_MUSIC)) runCatching { a.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0) }
        } else {
            val w = activity?.window ?: return
            brightness = (brightness + delta).coerceIn(0.01f, 1f)
            val lp = w.attributes
            lp.screenBrightness = brightness
            w.attributes = lp
            touchedBrightness = true
        }
        pulse(kind)
    }

    /** Remote keys: the system applies the change; we only show the capsule with the new value. */
    fun fromKey(kind: String) {
        if (kind == "volume") readVolume() else readBrightness()
        pulse(kind)
    }

    fun hide() { showing = null }

    fun restoreBrightness() {
        if (!touchedBrightness) return
        val w = activity?.window ?: return
        val lp = w.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        w.attributes = lp
    }

    companion object {
        fun kindOfKey(code: Int): String? = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> "volume"
            KeyEvent.KEYCODE_BRIGHTNESS_UP, KeyEvent.KEYCODE_BRIGHTNESS_DOWN -> "brightness"
            else -> null
        }
    }
}

@Composable
fun rememberPlayerLevelState(context: Context, activity: Activity?): PlayerLevelState {
    val state = remember { PlayerLevelState(context, activity) }
    DisposableEffect(Unit) { onDispose { state.restoreBrightness() } }
    LaunchedEffect(state.lastChange) {
        if (state.showing != null) { delay(1100); state.hide() }
    }
    return state
}

/** Touch strips on phones/tablets. The top and bottom edges stay free for the control bars and system gestures. */
fun Modifier.playerLevelGestures(state: PlayerLevelState, enabled: Boolean): Modifier =
    if (!enabled) this else this.pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val h = size.height.toFloat().coerceAtLeast(1f)
            val y = down.position.y
            if (y < h * 0.12f || y > h * 0.88f) return@awaitEachGesture
            val kind = if (down.position.x > size.width / 2f) "volume" else "brightness"
            var started = false
            val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume(); started = true
                state.begin(kind)
                state.change(kind, -over / (h * 0.6f))
            } ?: return@awaitEachGesture
            if (!started) return@awaitEachGesture
            verticalDrag(drag.id) { change ->
                val dy = change.position.y - change.previousPosition.y
                change.consume()
                state.change(kind, -dy / (h * 0.6f))
            }
        }
    }

/** The capsule itself: right edge for volume, left edge for brightness (absolute, not mirrored). */
@Composable
fun BoxScope.PlayerLevelIndicator(state: PlayerLevelState, accent: Color) {
    val kind = state.showing
    LevelCapsule(visible = kind == "volume", value = state.volume, accent = accent, volume = true,
        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 28.dp))
    LevelCapsule(visible = kind == "brightness", value = state.brightness, accent = accent, volume = false,
        modifier = Modifier.align(Alignment.CenterStart).padding(start = 28.dp))
}

@Composable
private fun LevelCapsule(visible: Boolean, value: Float, accent: Color, volume: Boolean, modifier: Modifier) {
    AnimatedVisibility(visible = visible, enter = fadeIn() + scaleIn(initialScale = 0.92f), exit = fadeOut() + scaleOut(targetScale = 0.92f), modifier = modifier) {
        val shape = RoundedCornerShape(24.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.width(46.dp).height(168.dp).clip(shape)
                    .background(Color(0xB30D0F13), shape)
                    .border(1.dp, Color(0x2EFFFFFF), shape),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(value.coerceIn(0f, 1f)).background(accent.copy(alpha = 0.92f)))
                val icon = when {
                    !volume -> Icons.Outlined.LightMode
                    value <= 0.001f -> Icons.AutoMirrored.Outlined.VolumeOff
                    else -> Icons.AutoMirrored.Outlined.VolumeUp
                }
                Icon(icon, contentDescription = if (volume) "الصوت" else "السطوع",
                    tint = if (value > 0.12f) Color(0xFF08090C) else Color.White,
                    modifier = Modifier.padding(bottom = 12.dp).size(22.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Accent of the active player theme (CineGlass gold), white for Classic. */
fun playerLevelAccent(pkg: com.apix.theme.core.ThemePackage?): Color {
    val raw = pkg?.let {
        (com.apix.theme.core.ThemeBinding.walk(it.tokens, "colors.gold")
            ?: com.apix.theme.core.ThemeBinding.walk(it.tokens, "colors.accent")
            ?: com.apix.theme.core.ThemeBinding.walk(it.tokens, "focus.color")) as? String
    } ?: return Color.White
    val hex = raw.removePrefix("#")
    val n = hex.toLongOrNull(16) ?: return Color.White
    return when (hex.length) { 6 -> Color(0xFF000000 or n); 8 -> Color(n); else -> Color.White }
}
