package com.apix.app.theme

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.apix.app.ui.theme.Gold
import com.apix.theme.core.ThemePackage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Non-destructive preview: the theme draws the real home hub, navigation is disabled. */
@Composable
fun ThemePreviewScreen(pkg: ThemePackage, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    val now = remember { Date() }
    val fr = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if ("app.home" in pkg.screens) {
            ThemedHome(
                pkg,
                SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now),
                SimpleDateFormat("EEEE، d MMMM", Locale("ar")).format(now),
                unread = 0, actions = HomeActions({}, {}, {}, {}, {}, {}), preview = true,
            )
        } else {
            Text("هذا الثيم لا يغيّر الشاشة الرئيسية؛ يظهر تصميمه داخل المشغل.", color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Color(0xCC000000)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("معاينة: ${pkg.manifest.name}", color = Gold)
            Button(onClick = onExit, modifier = Modifier.focusRequester(fr)) { Text("إنهاء المعاينة") }
        }
    }
}
