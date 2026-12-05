package com.apix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.ui.theme.Gold

@Composable
fun FullScreenLoader(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // APiX Logo
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
                        append("AP")
                    }
                    withStyle(SpanStyle(color = Gold, fontWeight = FontWeight.ExtraBold)) {
                        append("iX")
                    }
                },
                fontSize = 48.sp
            )
            Spacer(Modifier.height(32.dp))
            CircularProgressIndicator(
                color = Gold,
                trackColor = Color(0xFF333333),
                strokeWidth = 4.dp,
                modifier = Modifier.size(48.dp)
            )
        }
    }
}

@Composable
fun ApixLogo(fontSize: Int = 28, modifier: Modifier = Modifier) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
                append("AP")
            }
            withStyle(SpanStyle(color = Gold, fontWeight = FontWeight.ExtraBold)) {
                append("iX")
            }
        },
        fontSize = fontSize.sp,
        modifier = modifier
    )
}

/**
 * Landscape-only sidebar header: "APi" white + "X" gold with a thin golden light arc under
 * the word. Occupies the same 76dp block the old gold bar + wordmark used, so nothing else
 * in the sidebar moves. Portrait layouts keep using [ApixLogo].
 */
@Composable
fun LandscapeSidebarLogo(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().height(76.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) { append("APi") }
                    withStyle(SpanStyle(color = Gold, fontWeight = FontWeight.ExtraBold)) { append("X") }
                },
                fontSize = 30.sp,
                letterSpacing = 0.5.sp,
                maxLines = 1
            )
            androidx.compose.foundation.Canvas(
                modifier = Modifier.fillMaxWidth(0.82f).height(14.dp)
            ) {
                val w = size.width
                val h = size.height
                val arc = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, h * 0.85f)
                    quadraticBezierTo(w / 2f, -h * 0.35f, w, h * 0.85f)
                }
                val glow = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.5f to Gold.copy(alpha = 0.28f),
                    1f to Color.Transparent
                )
                val line = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.25f to Gold.copy(alpha = 0.55f),
                    0.5f to Gold,
                    0.75f to Gold.copy(alpha = 0.55f),
                    1f to Color.Transparent
                )
                drawPath(arc, glow, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawPath(arc, line, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
    }
}
