package com.apix.pc.player.subtitles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Draws the active cue the way Android's SubtitleView is configured: outlined text,
 * 5.33% of the player height × size, optional black box at the chosen opacity,
 * lifted from the bottom by `position`%.
 */
@Composable
fun SubtitleOverlay(text: String?, appearance: SubtitleAppearance, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val fontSize = with(density) { (maxHeight * (0.0533f * appearance.size.coerceIn(50, 200) / 100f)).toSp() }
        val bottom = maxHeight * (appearance.position.coerceIn(0, 45) / 100f)
        val fg = Color(appearance.color)
        Box(Modifier.fillMaxSize().padding(bottom = bottom, start = 48.dp, end = 48.dp), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .then(if (appearance.background) Modifier.background(Color.Black.copy(alpha = appearance.opacity.coerceIn(0, 100) / 100f), RoundedCornerShape(4.dp)) else Modifier)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                val base = TextStyle(fontSize = fontSize, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, lineHeight = fontSize * 1.2f)
                Text(text, style = base.copy(color = Color.Black, drawStyle = Stroke(width = with(density) { 3.dp.toPx() })))
                Text(text, style = base.copy(color = fg))
            }
        }
    }
}
