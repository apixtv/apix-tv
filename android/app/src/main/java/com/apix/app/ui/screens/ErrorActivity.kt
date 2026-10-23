package com.apix.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.security.Enforcement

/**
 * Native block and error screen.
 * Replaces hard crashes / silent kills with a clear incident error code and support link.
 */
class ErrorActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Wipe sensitive local cache immediately on security violation
        try { Enforcement.wipeChannelCache(this) } catch (_: Throwable) {}

        val errorCode = intent?.getStringExtra("error_code") ?: "ERR-849201"
        val errorReason = intent?.getStringExtra("error_reason") ?: "تم رصد تعارض في بيئة التشغيل أو حظر على هذا الجهاز."
        val telegramUrl = intent?.getStringExtra("telegram_url")?.takeIf { it.isNotBlank() } ?: "https://t.me/apix_tv"

        setContent {
            MaterialTheme {
                ErrorScreen(
                    errorCode = errorCode,
                    reason = errorReason,
                    onContactSupport = {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(telegramUrl))
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(intent)
                        } catch (_: Exception) {}
                    },
                    onExit = { finishAffinity() }
                )
            }
        }
    }
}

@Composable
fun ErrorScreen(
    errorCode: String,
    reason: String,
    onContactSupport: () -> Unit,
    onExit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F0E13))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .background(Color(0xFF1B1924), RoundedCornerShape(20.dp))
                .padding(32.dp)
        ) {
            Text(
                text = "⚠️ تنبيه أمني",
                color = Color(0xFFFF5252),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                color = Color(0xFF2A2638),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = "ERROR CODE: ",
                    color = Color(0xFFFFD700),
                    fontSize = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = reason,
                color = Color(0xFFD1D0DC),
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "يرجى تزويد الدعم الفني بكود الخطأ أعلاه لمراجعة حالة الجهاز.",
                color = Color(0xFF8E8B9E),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))

            Button(
                onClick = onContactSupport,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E86DE)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "تواصل مع الإدارة حول الخطأ",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onExit,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "إغلاق التطبيق",
                    color = Color(0xFFB0B0C0),
                    fontSize = 14.sp
                )
            }
        }
    }
}
