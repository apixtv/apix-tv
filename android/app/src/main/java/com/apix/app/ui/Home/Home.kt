package com.apix.app.ui.Home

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
                                com.lagradost.cloudstream3.apix.ApixLauncherActivity::class.java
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

            HomePage.Settings -> SettingsScreen(
                onBack = backToHome
            )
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
    onSettings: () -> Unit
) {
    var now by remember { mutableStateOf(Date()) }
    val liveFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { liveFocus.requestFocus() }
        while (true) { now = Date(); delay(1000) }
    }
    val dateText = remember(now) { SimpleDateFormat("EEEE، d MMMM", Locale("ar")).format(now) }
    val timeText = remember(now) { SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now) }

    val live = TileSpec("بث مباشر", "جميع القنوات المباشرة وأقوى البطولات", com.apix.app.R.drawable.home_live_thumb, onLive)
    val movies = TileSpec("أفلام ومسلسلات", "أحدث الأفلام العالمية والمسلسلات", com.apix.app.R.drawable.home_movies_thumb, onMovies)
    val settings = TileSpec("الإعدادات", "الحساب والسيرفر وتخصيص التطبيق", com.apix.app.R.drawable.home_settings_thumb, onSettings)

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
                TopBar(dateText, timeText)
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
        }
    }
}

@Composable
private fun TopBar(date: String, time: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(time, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(date, color = Color(0xFFD9C79B), fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        RoundIcon(Icons.Filled.Notifications)
        Spacer(Modifier.width(10.dp))
        RoundIcon(Icons.Filled.Person)
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Color(0x88000000)).border(1.dp, HomeGold.copy(alpha = 0.7f), CircleShape),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = HomeGold, modifier = Modifier.size(22.dp)) }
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
