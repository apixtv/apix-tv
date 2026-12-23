package com.apix.app.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The one loading screen of the app (runtime 1.2): the same look as the start-up splash — the
 * APiX logo with its light sweep and a thin progress bar — used while the player fetches watch
 * sources and while the live section loads its channels. Colours, bar style ("bar" | "dots" |
 * "pulse"), logo visibility and the label come from the theme's `ui.loader`.
 *
 * [progress] null = indeterminate (the bar's light runs back and forth).
 */
@Composable
fun ApixLoadingScreen(
    status: String,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    error: String? = null,
    onBack: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
) {
    val l = ApixSkin.loader
    val bg = l?.background ?: SolidColor(Color.Black)
    val track = l?.track ?: Color(0x33FFFFFF)
    val bar = l?.bar ?: SolidColor(Color(0xFFEDEDF0))
    val text = l?.text ?: Color(0xFF8E8E93)
    val accent = l?.accent ?: Color(0xFFEDEDF0)
    val style = l?.style ?: "bar"
    Box(modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            if (l?.showLogo != false) {
                val tint = l?.logoTint
                AndroidView(
                    factory = { SplashLogoView(it) },
                    update = { v -> tint?.let { v.setTint(it.toArgb()) } },
                    modifier = Modifier.width((l?.logoWidth ?: 170f).dp),
                )
                Spacer(Modifier.height(34.dp))
            }
            if (error == null) {
                val w = (l?.barWidth ?: 150f).dp
                val h = (l?.barHeight ?: 4f).dp
                when (style) {
                    "dots" -> Dots(accent)
                    "pulse" -> {
                        val t = rememberInfiniteTransition(label = "pulse")
                        val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
                        Box(Modifier.width(w).height(h).clip(RoundedCornerShape(50)).background(bar, alpha = a))
                    }
                    else -> Box(Modifier.width(w).height(h).clip(RoundedCornerShape(50)).background(track)) {
                        if (progress != null) {
                            val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(400), label = "p")
                            Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceAtLeast(0.04f)).clip(RoundedCornerShape(50)).background(bar))
                        } else {
                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                val t = rememberInfiniteTransition(label = "run")
                                val x by t.animateFloat(-0.35f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
                                Box(Modifier.offset(x = maxWidth * x).width(maxWidth * 0.35f).fillMaxHeight().clip(RoundedCornerShape(50)).background(bar))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            Text(
                error ?: (ApixSkin.loadingLabel?.takeIf { status.isBlank() } ?: status),
                color = if (error != null) (ApixSkin.screen?.danger ?: Color(0xFFE5484D)) else text,
                fontSize = 13.sp, textAlign = TextAlign.Center,
            )
            if (error != null || onBack != null) {
                Spacer(Modifier.height(22.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val first = remember { FocusRequester() }
                    if (error != null && onRetry != null) LoaderButton("إعادة المحاولة", primary = true, Modifier.focusRequester(first), onRetry)
                    if (onBack != null) LoaderButton("رجوع", primary = error == null || onRetry == null, if (error == null || onRetry == null) Modifier.focusRequester(first) else Modifier, onBack)
                    LaunchedEffect(error) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
                }
            }
        }
    }
}

@Composable
private fun LoaderButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val s = ApixSkin.screen
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape((s?.buttonRadius ?: 22f).dp)
    val bg = if (primary) (s?.secondaryButtonBackground ?: Color(0x1FFFFFFF)) else Color.Transparent
    Box(
        modifier.clip(shape).background(bg)
            .border(if (focused) 2.dp else 1.dp, if (focused) (s?.accent ?: Color.White) else Color(0x33FFFFFF), shape)
            .clickable(interactionSource = src, indication = null) { onClick() }
            .padding(horizontal = 26.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = s?.secondaryButtonText ?: Color(0xFFEDEDF0), fontSize = 14.sp) }
}

@Composable
private fun Dots(color: Color) {
    val t = rememberInfiniteTransition(label = "dots")
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { i ->
            val a by t.animateFloat(0.2f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 180), RepeatMode.Reverse), label = "d$i")
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = a)))
        }
    }
}
