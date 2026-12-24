package com.apix.app.ui.Home

import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Palette
import androidx.compose.ui.draw.scale
import com.apix.app.notification.SmartNotification
import com.apix.app.notification.SmartNotificationManager
import android.content.Context
import android.content.Intent

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

private val HomeGold = Color(0xFFFFC94A)
private val HomeGoldDark = Color(0xFF6E4D13)

@Composable
fun HomeRoot(onOpenLive: () -> Unit) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(HomePage.Home) }
    val backToHome: () -> Unit = { page = HomePage.Home }

    BackHandler(enabled = page != HomePage.Home) {
        backToHome()
    }

    AnimatedContent(
        targetState = page,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "home-pages"
    ) { target ->
        when (target) {
            HomePage.Home -> HomeScreen(
                onLive = onOpenLive,
                onMovies = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                context,
                                com.apix.app.ui.Home.Movies.ApixLauncherActivity::class.java
                            )
                        )
                    }.onFailure {
                        android.widget.Toast.makeText(
                            context,
                            "تعذر فتح قسم الأفلام",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onSettings = { page = HomePage.Settings }
            )

            HomePage.Movies -> HomeScreen(
                onLive = onOpenLive,
                onMovies = { page = HomePage.Home },
                onSettings = { page = HomePage.Settings }
            )

            HomePage.Settings -> SettingsScreen(onBack = backToHome)
        }
    }
}

private enum class HomePage {
    Home,
    Movies,
    Settings
}


private data class TileSpec(val title: String, val subtitle: String, val image: Int, val onClick: () -> Unit)

@Composable
private fun HomeScreen(
    onLive: () -> Unit,
    onMovies: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var unreadCount by remember { mutableStateOf(SmartNotificationManager.getUnreadCount(context)) }
    val liveFocus = remember { FocusRequester() }
    // «إظهار الثيمات» from the admin panel, read live on every visit (no app update needed).
    var showThemesButton by remember { mutableStateOf(com.apix.app.theme.ServerThemeSync.cachedShowThemes(context)) }
    var showThemePicker by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.apix.app.theme.ServerThemeSync.fetchCatalog(context).show } }
                .onSuccess { showThemesButton = it }
            delay(60_000)
        }
    }

    LaunchedEffect(Unit) {
        SmartNotificationManager.checkSubscriptionExpiry(context)
        unreadCount = SmartNotificationManager.getUnreadCount(context)
        runCatching { liveFocus.requestFocus() }
        while (true) { now = Date(); delay(1000) }
    }
    val dateText = remember(now) { SimpleDateFormat("EEEE، d MMMM", Locale("ar")).format(now) }
    val timeText = remember(now) { SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now) }

    val live = TileSpec("بث مباشر", "جميع القنوات المباشرة وأقوى البطولات", com.apix.app.R.drawable.home_live_thumb, onLive)
    val movies = TileSpec("أفلام ومسلسلات", "أحدث الأفلام العالمية والمسلسلات", com.apix.app.R.drawable.home_movies_thumb, onMovies)
    val settings = TileSpec("الإعدادات", "الحساب والسيرفر وتخصيص التطبيق", com.apix.app.R.drawable.home_settings_thumb, onSettings)

    // Active theme (if any) draws the hub; the dialogs below stay the app's own.
    val themed = com.apix.app.theme.AndroidThemeEngine.activeFor(context, "app.home")
    if (themed != null) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            com.apix.app.theme.ThemedHome(
                themed, timeText, dateText, unreadCount,
                com.apix.app.theme.HomeActions(
                    openLive = onLive, openMovies = onMovies, openSettings = onSettings,
                    openNotifications = { showNotificationsDialog = true },
                    openProfile = { showProfileDialog = true },
                    openThemes = { if (showThemesButton) showThemePicker = true },
                ),
                showThemes = showThemesButton,
            )
            if (showThemePicker && showThemesButton) com.apix.app.theme.ThemePickerDialog(onDismiss = { showThemePicker = false })
            if (showProfileDialog) ProfileDialog(onDismiss = { showProfileDialog = false })
            if (showNotificationsDialog) {
                SmartNotificationsDialog(
                    onDismiss = {
                        showNotificationsDialog = false
                        unreadCount = SmartNotificationManager.getUnreadCount(context)
                    },
                    onOpenItem = { targetItemId ->
                        runCatching {
                            context.startActivity(
                                Intent(context, com.apix.app.ui.Home.Movies.ApixLauncherActivity::class.java).apply {
                                    putExtra("open_item_id", targetItemId)
                                }
                            )
                        }
                    }
                )
            }
        }
        return
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val landscape = maxWidth > maxHeight
            Image(
                painter = painterResource(com.apix.app.R.drawable.home_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0x99000000), Color(0x55000000), Color(0xEE000000)))
                )
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = if (landscape) 40.dp else 16.dp, vertical = if (landscape) 20.dp else 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TopBar(
                    date = dateText,
                    time = timeText,
                    unreadNotifications = unreadCount,
                    onNotificationsClick = {
                        showNotificationsDialog = true
                    },
                    onProfileClick = {
                        showProfileDialog = true
                    },
                    onThemesClick = if (showThemesButton) ({ showThemePicker = true }) else null,
                )
                Spacer(Modifier.height(if (landscape) 8.dp else 28.dp))
                Logo(big = !landscape)
                Spacer(Modifier.height(if (landscape) 18.dp else 28.dp))
                if (landscape) {
                    Row(
                        Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // RTL: first item sits on the right → Live on the right like the reference.
                        PosterTile(live, Modifier.weight(1f).fillMaxHeight(0.92f).focusRequester(liveFocus))
                        PosterTile(movies, Modifier.weight(1f).fillMaxHeight(0.92f))
                        PosterTile(settings, Modifier.weight(1f).fillMaxHeight(0.92f))
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        WideTile(live, Modifier.fillMaxWidth().weight(1f).focusRequester(liveFocus))
                        WideTile(movies, Modifier.fillMaxWidth().weight(1f))
                        WideTile(settings, Modifier.fillMaxWidth().weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("كل ما تحب .. في مكان واحد", color = Color(0xFFBFA978), fontSize = 12.sp)
            }

            if (showProfileDialog) {
                ProfileDialog(onDismiss = { showProfileDialog = false })
            }
            if (showThemePicker && showThemesButton) {
                com.apix.app.theme.ThemePickerDialog(onDismiss = { showThemePicker = false })
            }

            if (showNotificationsDialog) {
                SmartNotificationsDialog(
                    onDismiss = {
                        showNotificationsDialog = false
                        unreadCount = SmartNotificationManager.getUnreadCount(context)
                    },
                    onOpenItem = { targetItemId ->
                        runCatching {
                            context.startActivity(
                                Intent(context, com.apix.app.ui.Home.Movies.ApixLauncherActivity::class.java).apply {
                                    putExtra("open_item_id", targetItemId)
                                }
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun TopBar(
    date: String,
    time: String,
    unreadNotifications: Int,
    onNotificationsClick: () -> Unit,
    onProfileClick: () -> Unit,
    onThemesClick: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(time, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(date, color = Color(0xFFD9C79B), fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        if (onThemesClick != null) {
            RoundIcon(icon = Icons.Filled.Palette, badgeCount = 0, onClick = onThemesClick)
            Spacer(Modifier.width(12.dp))
        }
        RoundIcon(
            icon = Icons.Filled.Notifications,
            badgeCount = unreadNotifications,
            onClick = onNotificationsClick,
        )
        Spacer(Modifier.width(12.dp))
        RoundIcon(
            icon = Icons.Filled.Person,
            badgeCount = 0,
            onClick = onProfileClick,
        )
    }
}

@Composable
private fun RoundIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    badgeCount: Int = 0,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.15f else 1f, label = "icon_scale")
    val borderCol by androidx.compose.animation.animateColorAsState(if (focused) HomeGold else HomeGold.copy(alpha = 0.5f), label = "icon_border")
    val borderWidth = if (focused) 2.5.dp else 1.dp
    val bgCol = if (focused) HomeGold.copy(alpha = 0.25f) else Color(0xAA000000)

    Box(
        modifier = Modifier
            .scale(scale)
            .size(46.dp)
            .clip(CircleShape)
            .background(bgCol)
            .border(borderWidth, borderCol, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = HomeGold, modifier = Modifier.size(22.dp))
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE53935)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (badgeCount > 9) "+9" else "$badgeCount",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun ProfileDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val gateSp = remember { context.getSharedPreferences("gate_prefs", Context.MODE_PRIVATE) }
    val deviceId = remember { runCatching { com.apix.app.security.DeviceIntegrity.deviceId(context) }.getOrDefault("غير معروف") }
    val model = remember { "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}" }
    val androidVer = remember { "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})" }
    val username = remember { gateSp.getString("vip_username", "").orEmpty().ifBlank { "مستخدم مسجل" } }
    val code = remember { gateSp.getString("bypass_code_used", "").orEmpty() }
    val deviceCount = remember { gateSp.getInt("vip_device_count", -1) }
    val maxDevices = remember { gateSp.getInt("vip_max_devices", -1) }
    val expiresAt = remember { gateSp.getString("vip_expires_at", "").orEmpty() }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { closeFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14120E)),
            border = BorderStroke(1.5.dp, HomeGold),
            modifier = Modifier.fillMaxWidth(0.92f).padding(12.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(60.dp).clip(CircleShape).background(HomeGold.copy(alpha = 0.2f)).border(1.5.dp, HomeGold, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = HomeGold, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text("الملف الشخصي ومعلومات الجهاز", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(username, color = HomeGold, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))

                ProfileInfoRow("كود التفعيل:", if (code.isNotBlank()) code else "مفعل")
                ProfileInfoRow("حالة الحساب:", if (code.isNotBlank()) "نشط (VIP)" else "مفعل")
                if (deviceCount > 0 && maxDevices > 0) {
                    ProfileInfoRow("الأجهزة المسجلة:", "$deviceCount من $maxDevices أجهزة")
                }
                if (expiresAt.isNotBlank()) {
                    ProfileInfoRow("تاريخ الانتهاء:", expiresAt)
                }
                ProfileInfoRow("طراز الجهاز:", model)
                ProfileInfoRow("إصدار النظام:", androidVer)
                ProfileInfoRow("معرف الجهاز (ID):", if (deviceId.length > 16) deviceId.take(16) + "..." else deviceId)

                Spacer(Modifier.height(20.dp))
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (focused) HomeGold else HomeGold.copy(alpha = 0.2f))
                        .border(if (focused) 2.5.dp else 1.dp, HomeGold, RoundedCornerShape(12.dp))
                        .clickable(interactionSource = interaction, indication = null, onClick = onDismiss)
                        .focusable(interactionSource = interaction)
                        .focusRequester(closeFocus)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("إغلاق", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ProfileInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFAAAAAA), fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SmartNotificationsDialog(
    onDismiss: () -> Unit,
    onOpenItem: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var notifications by remember { mutableStateOf(SmartNotificationManager.getNotifications(context)) }
    var notifyEpisodes by remember { mutableStateOf(SmartNotificationManager.isEpisodeNotificationsEnabled(context)) }
    var notifyExpiry by remember { mutableStateOf(SmartNotificationManager.isExpiryNotificationsEnabled(context)) }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        SmartNotificationManager.markAllAsRead(context)
        runCatching { closeFocus.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14120E)),
            border = BorderStroke(1.5.dp, HomeGold),
            modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.88f).padding(8.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Notifications, null, tint = HomeGold, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("مركز الإشعارات الذكية", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }

                    if (notifications.isNotEmpty()) {
                        TextButton(onClick = {
                            SmartNotificationManager.clearAll(context)
                            notifications = emptyList()
                        }) {
                            Text("مسح الإشعارات", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Notification list
                if (notifications.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.NotificationsNone, null, tint = Color.Gray, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("لا توجد إشعارات حالياً", color = Color.Gray, fontSize = 13.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(notifications) { item ->
                            HomeNotificationCard(item, onOpenItem = {
                                onDismiss()
                                onOpenItem(it)
                            })
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.5f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (focused) HomeGold else HomeGold.copy(alpha = 0.2f))
                        .border(if (focused) 2.5.dp else 1.dp, HomeGold, RoundedCornerShape(12.dp))
                        .clickable(interactionSource = interaction, indication = null, onClick = onDismiss)
                        .focusable(interactionSource = interaction)
                        .focusRequester(closeFocus)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("إغلاق", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun HomeNotificationCard(
    item: SmartNotification,
    onOpenItem: (String) -> Unit
) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderCol = if (focused) HomeGold else Color(0xFF2C2417)
    val borderWidth = if (focused) 2.dp else 1.dp
    val timeAgo = remember(item.timestamp) {
        SimpleDateFormat("yyyy/MM/dd hh:mm a", Locale.getDefault()).format(Date(item.timestamp))
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = if (focused) Color(0xFF252018) else Color(0xFF181510)),
        border = BorderStroke(borderWidth, borderCol),
        modifier = Modifier
            .fillMaxWidth()
            .focusable(interactionSource = interaction)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(item.title, color = HomeGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(timeAgo, color = Color.Gray, fontSize = 10.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(item.message, color = Color.White, fontSize = 12.sp, lineHeight = 16.sp)

            if (item.actionText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                val actInteraction = remember { MutableInteractionSource() }
                val actFocused by actInteraction.collectIsFocusedAsState()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (actFocused) HomeGold else HomeGold.copy(alpha = 0.2f))
                        .border(if (actFocused) 2.dp else 1.dp, HomeGold, RoundedCornerShape(8.dp))
                        .clickable(interactionSource = actInteraction, indication = null) {
                            if (item.type == "expiry" && item.actionUrl.isNotBlank()) {
                                try {
                                    val it = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(item.actionUrl))
                                    context.startActivity(it)
                                } catch (e: Exception) {
                                    android.widget.Toast.makeText(context, "الرابط: ${item.actionUrl}", android.widget.Toast.LENGTH_LONG).show()
                                }
                            } else if (item.targetItemId.isNotBlank()) {
                                onOpenItem(item.targetItemId)
                            }
                        }
                        .focusable(interactionSource = actInteraction)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        item.actionText,
                        color = if (actFocused) Color.Black else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun Logo(big: Boolean) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White)) { append("AP") }
                    withStyle(SpanStyle(color = HomeGold)) { append("i") }
                    withStyle(SpanStyle(color = Color.White)) { append("X") }
                },
                fontSize = if (big) 56.sp else 46.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-1).sp
            )
            Box(Modifier.width(if (big) 120.dp else 96.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(Brush.horizontalGradient(listOf(Color.Transparent, HomeGold, Color.Transparent))))
        }
    }
}

/** Touch + D-pad: clickable() handles taps and Enter/DPAD_CENTER; focusable border for remotes. */
@Composable
private fun tileModifier(spec: TileSpec, shape: RoundedCornerShape, modifier: Modifier): Pair<Modifier, Boolean> {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val m = modifier
        .shadow(if (focused) 24.dp else 6.dp, shape, ambientColor = HomeGold, spotColor = HomeGold)
        .clip(shape)
        .background(Color(0xFF0B0906))
        .border(if (focused) 3.dp else 1.dp, if (focused) HomeGold else HomeGoldDark, shape)
        .clickable(interactionSource = src, indication = null) { spec.onClick() }
    return m to focused
}

@Composable
private fun ArrowCircle(size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).border(1.5.dp, HomeGold, CircleShape).background(Color(0x66000000)),
        contentAlignment = Alignment.Center
    ) { Text("←", color = HomeGold, fontSize = (size / 2).sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PosterTile(spec: TileSpec, modifier: Modifier) {
    val shape = RoundedCornerShape(24.dp)
    val (m, _) = tileModifier(spec, shape, modifier)
    Box(m) {
        Image(painterResource(spec.image), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xF2000000))))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(spec.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(spec.subtitle, color = Color(0xFFCFC6B4), fontSize = 12.sp, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            ArrowCircle(40)
        }
    }
}

@Composable
private fun WideTile(spec: TileSpec, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    val (m, _) = tileModifier(spec, shape, modifier)
    Row(m, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(spec.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(spec.subtitle, color = Color(0xFFCFC6B4), fontSize = 12.sp, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            ArrowCircle(34)
        }
        Box(Modifier.weight(1.15f).fillMaxHeight()) {
            Image(painterResource(spec.image), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF0B0906)))))
        }
    }
}
