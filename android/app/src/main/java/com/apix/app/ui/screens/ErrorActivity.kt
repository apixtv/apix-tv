package com.apix.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.security.Enforcement

private val Ink = Color(0xFF0A0A0F)
private val Panel = Color(0xFF14141C)
private val Gold = Color(0xFFFFC83D)
private val Soft = Color(0xFFB9B7C6)
private val Telegram = Color(0xFF229ED9)

/**
 * Lockout screen. Shows APiX TV branding, a numeric-only incident code and a Telegram button
 * that opens the link configured in the control panel. Fully usable with a TV remote.
 */
class ErrorActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try { Enforcement.wipeChannelCache(this) } catch (_: Throwable) {}

        val rawCode = intent?.getStringExtra("error_code").orEmpty()
        val errorCode = rawCode.filter { it.isDigit() }.ifEmpty { Enforcement.CODE_GENERIC }
        val errorReason = intent?.getStringExtra("error_reason")?.takeIf { it.isNotBlank() }
            ?: "تم رصد تعارض في بيئة التشغيل أو حظر على هذا الجهاز."
        val telegramUrl = intent?.getStringExtra("telegram_url")?.takeIf { it.isNotBlank() }
            ?: "https://t.me/apix_tv"

        val isVpnLock = errorCode == Enforcement.CODE_VPN
        setContent {
            MaterialTheme {
                ErrorScreen(
                    errorCode = errorCode,
                    reason = errorReason,
                    onContactSupport = {
                        try {
                            val i = Intent(Intent.ACTION_VIEW, Uri.parse(telegramUrl))
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(i)
                        } catch (_: Exception) {}
                    },
                    onExit = { finishAffinity() },
                    isVpnLock = isVpnLock,
                    onRecheck = {
                        if (com.apix.app.security.DeviceIntegrity.isVpnActive(this)) {
                            android.widget.Toast.makeText(this, "لا يمكن المتابعة: الـ VPN ما زال مفعلاً. أوقفه ثم أعد الفحص.", android.widget.Toast.LENGTH_LONG).show()
                        } else {
                            val i = Intent(this, com.apix.app.SplashActivity::class.java)
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            startActivity(i)
                            finish()
                        }
                    }
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Lockout cannot be dismissed with Back; use the Exit button.
    }
}

@Composable
fun ErrorScreen(
    errorCode: String,
    reason: String,
    onContactSupport: () -> Unit,
    onExit: () -> Unit,
    isVpnLock: Boolean = false,
    onRecheck: () -> Unit = {}
) {
    val telegramFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { telegramFocus.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF15121F), Ink, Color(0xFF050508))
                )
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .background(Panel, RoundedCornerShape(24.dp))
                .border(1.dp, Gold.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
                .padding(horizontal = 32.dp, vertical = 36.dp)
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Gold, fontWeight = FontWeight.Black)) { append("APiX") }
                    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Light)) { append(" TV") }
                },
                fontSize = 38.sp,
                letterSpacing = 3.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .width(48.dp)
                    .height(3.dp)
                    .background(Gold, RoundedCornerShape(2.dp))
            )

            Spacer(Modifier.height(28.dp))

            Text(
                text = "ERROR CODE: $errorCode",
                color = Gold,
                fontSize = 24.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(18.dp))

            Text(
                text = reason,
                color = Color(0xFFE6E4F0),
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "زوّد الدعم بهذا الرقم لمراجعة حالة الجهاز.",
                color = Soft,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(30.dp))

            FocusButton(
                text = "تواصل عبر تلجرام",
                container = Telegram,
                content = Color.White,
                focusRequester = telegramFocus,
                onClick = onContactSupport
            )

            Spacer(Modifier.height(12.dp))

            if (isVpnLock) {
                FocusButton(
                    text = "إعادة الفحص بعد إيقاف الـ VPN",
                    container = Gold,
                    content = Ink,
                    onClick = onRecheck
                )
                Spacer(Modifier.height(12.dp))
            }

            FocusButton(
                text = "إغلاق التطبيق",
                container = Color.Transparent,
                content = Soft,
                outlined = true,
                onClick = onExit
            )
        }
    }
}

@Composable
private fun FocusButton(
    text: String,
    container: Color,
    content: Color,
    outlined: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "lockoutBtnScale")
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .background(container, shape)
            .border(
                if (focused) BorderStroke(3.dp, Gold)
                else if (outlined) BorderStroke(1.dp, Soft.copy(alpha = 0.5f))
                else BorderStroke(0.dp, Color.Transparent),
                shape
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusable(interactionSource = source)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = content,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
