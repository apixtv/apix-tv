package com.apix.pc.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * "HDR" look for the player: a static colour layer drawn ABOVE the video surface.
 *
 * It never touches the stream or the decoder: no re-encode, no shader on the video, no
 * per-frame work. The layer is a few fixed gradients that the system compositor blends
 * once per frame like any translucent view, so TV boxes keep their decoding headroom.
 *  - edge vignette  → deeper blacks at the borders, more perceived contrast;
 *  - cool shadows at top/bottom + a faint warm mid-tone → the teal/amber HDR grade;
 *  - a soft centre lift → brighter highlights where the eye looks.
 */
@Composable
fun HdrColorLayer(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val r = maxOf(w, h) * 0.75f
        // Warm mid-tones over the whole frame.
        drawRect(Color(0xFFFFB066).copy(alpha = 0.045f))
        // Cool, deeper shadows at the top and bottom edges.
        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF06243A).copy(alpha = 0.22f),
                0.22f to Color.Transparent,
                0.78f to Color.Transparent,
                1f to Color(0xFF06243A).copy(alpha = 0.22f),
            )
        )
        // Centre highlight lift.
        drawRect(
            Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.055f),
                0.55f to Color.Transparent,
                center = Offset(w / 2f, h / 2f),
                radius = r,
            )
        )
        // Edge vignette for contrast.
        drawRect(
            Brush.radialGradient(
                0.55f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.38f),
                center = Offset(w / 2f, h / 2f),
                radius = r,
            )
        )
    }
}

/** The "HDR" mark: a rounded frame with the letters H D R, drawn as real vector strokes. */
val HdrIcon: ImageVector by lazy {
    fun ImageVector.Builder.stroke(d: String, width: Float) = addPath(
        pathData = addPathNodes(d),
        fill = null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
    ImageVector.Builder("HdrIcon", 24.dp, 24.dp, 24f, 24f).apply {
        stroke("M4,5.5 H20 A2.5,2.5 0 0 1 22.5,8 V16 A2.5,2.5 0 0 1 20,18.5 H4 A2.5,2.5 0 0 1 1.5,16 V8 A2.5,2.5 0 0 1 4,5.5 Z", 1.5f)
        // H
        stroke("M5,9 V15 M5,12 H8 M8,9 V15", 1.7f)
        // D
        stroke("M10.2,9 H11.6 C13.5,9 14.1,10.4 14.1,12 C14.1,13.6 13.5,15 11.6,15 H10.2 Z", 1.7f)
        // R
        stroke("M15.9,15 V9 H17.6 C18.7,9 19.3,9.7 19.3,10.6 C19.3,11.5 18.7,12.2 17.6,12.2 H15.9 M17.5,12.2 L19.3,15", 1.7f)
    }.build()
}

/**
 * Player control: translucent when off, solid white with a soft white halo when on.
 * Gold ring when focused by the remote (no zoom, so the row does not jump).
 */
@Composable
fun HdrToggleButton(on: Boolean, size: Int = 32, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size((size + 8).dp)
            .clip(CircleShape)
            .background(if (on) Color.White.copy(alpha = 0.18f) else Color.Transparent, CircleShape)
            .then(if (focused) Modifier.border(2.dp, Color(0xFFFFC94A), CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = HdrIcon,
            contentDescription = if (on) "إيقاف HDR" else "تشغيل HDR",
            tint = if (on) Color.White else Color.White.copy(alpha = 0.38f),
            modifier = Modifier.size((size * 0.85f).dp),
        )
    }
}

/**
 * Admin switch (system_settings.playerUiConfig.showHdrButton) + the user's on/off choice.
 * The last known admin value is cached so the button state is right before the network answers.
 */
object HdrSettings {
    private val prefs = java.util.prefs.Preferences.userRoot().node("com/apix/pc/player_ui")
    var buttonEnabled by androidx.compose.runtime.mutableStateOf(prefs.getBoolean("show_hdr_button", false))
        private set
    var userOn by androidx.compose.runtime.mutableStateOf(prefs.getBoolean("hdr_on", false))
        private set
    val active: Boolean get() = buttonEnabled && userOn

    fun toggle() {
        userOn = !userOn
        prefs.putBoolean("hdr_on", userOn)
    }

    /** Called from a background thread when a player opens. */
    fun refresh() {
        val value = com.apix.pc.data.SupabaseClient.fetchSettingValue("playerUiConfig") ?: return
        val flag = value.optBoolean("showHdrButton", false)
        buttonEnabled = flag
        prefs.putBoolean("show_hdr_button", flag)
    }
}
