package com.apix.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Android-style toast at the bottom centre of the window. */
@Composable
fun BoxScope.ToastHost() {
    val current = DesktopToast.message.value
    var visible by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(current) {
        val (msg, until) = current ?: return@LaunchedEffect
        text = msg; visible = true
        delay((until - System.currentTimeMillis()).coerceAtLeast(500))
        visible = false
        if (DesktopToast.message.value == current) DesktopToast.message.value = null
    }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) {
        Text(
            text, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 520.dp)
                .background(Color(0xE6222222), RoundedCornerShape(22.dp))
                .padding(horizontal = 20.dp, vertical = 12.dp)
        )
    }
}
