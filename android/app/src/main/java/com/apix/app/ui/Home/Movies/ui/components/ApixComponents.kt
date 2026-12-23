package com.apix.app.ui.Home.Movies.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import coil.compose.AsyncImage
import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.ui.theme.*

private data class NavSpec(val tab: ApixTab, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun AppTopBar(title: String, onSearch: (() -> Unit)? = null, onBack: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
            Text(text = title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (onSearch != null) IconButton(onClick = onSearch) { Icon(Icons.Default.Search, null, tint = Color.White) }
    }
}

/**
 * Transparent action button that highlights in gold when focused (TV remote) or pressed (touch).
 */
@Composable
fun ApixActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || pressed
    val scale by animateFloatAsState(1f, label = "action_scale")
    val bg by animateColorAsState(if (active) ApixGold else Color.Transparent, label = "action_bg")
    val borderColor by animateColorAsState(
        when { active -> ApixGold; highlighted -> ApixGold; else -> Color(0xFF4A4A4A) },
        label = "action_border",
    )
    val fg = if (active) Color.Black else Color.White
    Surface(
        color = bg,
        shape = RoundedCornerShape(20.dp),
        // Scale AFTER focusable: the focus/bring-into-view bounds stay unscaled, so the
        // scrolling row does not chase the growing card (the TV "shake").
        modifier = modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .scale(scale)
            .border(if (active) 3.dp else 1.dp, borderColor, RoundedCornerShape(20.dp)),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = if (active) Color.Black else ApixGold, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
fun HeroCard(
    item: ApixItem,
    favorite: Boolean,
    onPlay: () -> Unit,
    onFav: () -> Unit,
    modifier: Modifier = Modifier,
    lockedUntil: String? = null,
    /** TV remote: D-pad RIGHT on «شاهد الآن» (the right-most button in RTL) → previous work. */
    onRemotePrev: (() -> Unit)? = null,
    /** TV remote: D-pad LEFT on the favourite button (the left-most button) → next work. */
    onRemoteNext: (() -> Unit)? = null,
    /** TV remote: D-pad DOWN from either button jumps straight here (e.g. «المزيد» of history). */
    buttonsDown: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(24.dp)
    val posterImg = item.posterUrl.ifBlank { item.backdropUrl }
    val backdropImg = item.backdropUrl.ifBlank { item.posterUrl }

    // The card height is driven ONLY by its text/poster content. Background art uses
    // matchParentSize(), so a tall season/backdrop image can never stretch the card.
    Box(
        modifier = modifier
            .fillMaxWidth()
            // Fixed height: neither the backdrop art nor longer titles/overviews may change
            // the card's size (Blade Runner 2099 / LOTR used to differ from Queen of Tears).
            .height(250.dp)
            .clip(shape)
            .border(1.dp, Color.White.copy(alpha = 0.15f), shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF221E18), Color(0xFF0D0D0D))))
    ) {
        if (backdropImg.isNotBlank()) {
            AsyncImage(
                model = backdropImg,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(
            modifier = Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.45f),
                        Color.Black.copy(alpha = 0.85f),
                        Color.Black.copy(alpha = 0.96f)
                    )
                )
            )
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (posterImg.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .width(112.dp)
                        .height(168.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                        .background(Color(0xFF1A1A1A))
                ) {
                    AsyncImage(
                        model = posterImg,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
            ) {
                // Text block takes ONLY the space left after the action row is measured.
                // On phones with a large system font a long title + overview used to eat the
                // whole fixed-height card and squash the "شاهد الآن" button to a thin pill.
                Column(
                    modifier = Modifier.weight(1f, fill = false).clipToBounds(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        item.subtitle.ifBlank { "الأبرز الآن" },
                        color = ApixGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    val longTitle = item.title.length > 22
                    Text(
                        item.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.overview.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            item.overview,
                            color = Color(0xFFD6D6D6),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            // Long (two-line) titles leave room for one overview line only.
                            maxLines = if (longTitle || lockedUntil != null) 1 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (lockedUntil != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, null, tint = ApixGold, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(lockedUntil, color = ApixGold, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.height(44.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val downMod = if (buttonsDown != null) Modifier.focusProperties { down = buttonsDown } else Modifier
                    ApixActionButton(
                        text = if (lockedUntil != null) "مقفلة" else "شاهد الآن",
                        icon = if (lockedUntil != null) Icons.Default.Lock else Icons.Default.PlayArrow,
                        onClick = if (lockedUntil != null) ({}) else onPlay,
                        modifier = Modifier.weight(1f, fill = false).fillMaxHeight()
                            .then(downMod)
                            .then(remoteEdgeKey(androidx.compose.ui.input.key.Key.DirectionRight, onRemotePrev)),
                    )
                    HeroIconButton(
                        icon = if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (favorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                        highlighted = favorite,
                        onClick = onFav,
                        modifier = downMod.then(remoteEdgeKey(androidx.compose.ui.input.key.Key.DirectionLeft, onRemoteNext)),
                    )
                }
            }
        }
    }
}

/** Consumes one D-pad direction on a focused hero button and runs [action] instead. */
private fun remoteEdgeKey(key: androidx.compose.ui.input.key.Key, action: (() -> Unit)?): Modifier =
    if (action == null) Modifier else Modifier.onPreviewKeyEvent { ev ->
        if (ev.key != key) return@onPreviewKeyEvent false
        if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) action()
        true
    }

@Composable
private fun HeroIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || pressed
    val bg by animateColorAsState(if (active) ApixGold else Color.Transparent, label = "hero_icon_bg")
    Surface(
        color = bg,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .size(44.dp)
            .border(if (active) 3.dp else 1.dp, if (active || highlighted) ApixGold else Color(0xFF4A4A4A), RoundedCornerShape(20.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = if (active) Color.Black else ApixGold, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    onMore: (() -> Unit)? = null,
    moreFocusRequester: FocusRequester? = null,
    /** TV remote: where D-pad DOWN from «المزيد» goes (e.g. the first history card). */
    moreDown: FocusRequester? = null,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(24.dp).background(ApixGold, RoundedCornerShape(999.dp)))
            Spacer(Modifier.width(10.dp))
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (onMore != null) {
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Surface(
                color = if (focused) ApixGold else Color.Transparent,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .then(if (moreFocusRequester != null) Modifier.focusRequester(moreFocusRequester) else Modifier)
                    .then(if (moreDown != null) Modifier.focusProperties { down = moreDown } else Modifier)
                    .border(if (focused) 3.dp else 1.dp, if (focused) ApixGold else Color(0xFF3A3A3A), RoundedCornerShape(16.dp))
                    .clickable(interactionSource = interaction, indication = null, onClick = onMore)
                    .focusable(interactionSource = interaction),
            ) {
                Text("المزيد", color = if (focused) Color.Black else ApixGold, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
fun StudioCard(studio: ApixStudio, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(1f, label = "studio_scale")
    val studioColor = remember(studio.accent) {
        runCatching { Color(android.graphics.Color.parseColor(studio.accent)) }.getOrDefault(ApixGold)
    }
    val shape = RoundedCornerShape(24.dp)
    // Same card as the iOS app (ApixStudioCard): accent-tinted gradient, centred logo, the
    // studio name under it and a thin accent border (gold and thicker when focused on TV).
    Box(
        modifier = modifier
            .size(width = 170.dp, height = 118.dp)
            .scale(scale)
            .clip(shape)
            .background(
                Brush.linearGradient(listOf(studioColor.copy(alpha = 0.35f), ApixSurface2))
            )
            .border(
                if (focused) 2.5.dp else 1.dp,
                if (focused) ApixGold else studioColor.copy(alpha = 0.45f),
                shape,
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (studio.logo.startsWith("builtin:")) {
                BuiltinStudioLogo(studio.logo.removePrefix("builtin:"), Modifier.size(width = 120.dp, height = 44.dp))
            } else if (studio.logo.isNotBlank()) {
                AsyncImage(
                    model = studio.logo,
                    contentDescription = studio.name,
                    modifier = Modifier.size(width = 110.dp, height = 44.dp),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.Center,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                studio.name,
                color = Color.White,
                fontWeight = FontWeight.Black,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun CollectionCard(
    item: ApixItem,
    index: Int = 1,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(1f, label = "col_scale")
    val border by animateColorAsState(if (focused) ApixGold else Color(0xFF2A2A2A), label = "col_border")

    Box(
        modifier = modifier
            .width(280.dp)
            .height(160.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .scale(scale)
            .clip(RoundedCornerShape(18.dp))
            .border(if (focused) 2.5.dp else 1.dp, border, RoundedCornerShape(18.dp))
            .background(Color(0xFF1E1E1E))
    ) {
        val bannerImg = item.backdropUrl.ifBlank { item.posterUrl }
        if (bannerImg.isNotBlank()) {
            AsyncImage(
                model = bannerImg,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                )
            )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        ) {
            Text(
                item.title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.year.isNotBlank()) {
                Text(item.year, color = ApixGold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun PosterCard(item: ApixItem, focused: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier, onFavorite: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val hasFocus by interaction.collectIsFocusedAsState()
    val active = focused || hasFocus
    val scale by animateFloatAsState(1f, label = "poster_scale")
    val border by animateColorAsState(if (active) ApixGold else Color(0xFF2A2A2A), label = "poster_border")
    val borderWidth = if (active) 3.dp else 1.dp
    Column(modifier = modifier.width(160.dp).clickable(interactionSource = interaction, indication = null, onClick = onClick).focusable(interactionSource = interaction).scale(scale)) {
        Box(modifier = Modifier.height(240.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFF202020)).border(borderWidth, border, RoundedCornerShape(22.dp)), contentAlignment = Alignment.BottomStart) {

            val art = item.posterUrl.ifBlank { item.backdropUrl }
            if (art.isNotBlank()) {
                AsyncImage(
                    model = art,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                        )
                    )
                )
            }
            if (onFavorite != null) {
                IconButton(onClick = onFavorite, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(40.dp).background(ApixSurface, CircleShape)) {
                    Icon(Icons.Default.Favorite, contentDescription = "إزالة من المفضلة", tint = ApixGold, modifier = Modifier.size(20.dp))
                }
            }
            Column(modifier = Modifier.padding(14.dp)) {
                if (item.rating.isNotBlank()) {
                    Text("★ ${item.rating}", color = ApixGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                }
                Text(item.year.ifBlank { "" }, color = ApixGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (art.isBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(item.title, color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.subtitle, color = ApixGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun CategoryPill(title: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = if (selected) ApixGold else if (focused) Color(0xFF2A2A2A) else ApixSurface2
    val fg = if (selected) Color.Black else Color.White
    val border = if (focused) ApixGold else if (selected) ApixGold.copy(alpha = 0.5f) else Color.Transparent
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier
            .border(if (focused) 2.dp else if (selected) 1.dp else 0.dp, border, RoundedCornerShape(999.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
    ) {
        Text(title, color = fg, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SettingsRow(title: String, subtitle: String, trailing: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(ApixSurface).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = ApixGray, fontSize = 12.sp)
        }
        trailing()
    }
}

/** Classic tabs, minus those the theme hides (`ui.movies.hiddenTabs`) and in its order. */
private val NAV_TABS get() = com.apix.app.theme.ApixSkin.let { k -> k.arrange(NAV_TABS_ALL, { it.tab.name.lowercase() }, k.tabOrder, k.hiddenTabs) }
private val NAV_TABS_ALL = listOf(
    NavSpec(ApixTab.HOME, "الرئيسية", Icons.Filled.Home),
    NavSpec(ApixTab.MOVIES, "الأفلام", Icons.Outlined.LocalMovies),
    NavSpec(ApixTab.SERIES, "المسلسلات", Icons.Outlined.Tv),
    NavSpec(ApixTab.ANIME, "الأنمي", Icons.Filled.PlayCircle),
    NavSpec(ApixTab.SETTINGS, "الإعدادات", Icons.Filled.Settings),
)

/**
 * Bottom bar, same look as the iOS app (MoviesApp.swift bottomNav): #131313 bar, icon over a
 * bold Arabic label, gold when selected and soft grey otherwise, no Material indicator pill.
 */
@Composable
fun BottomNav(current: ApixTab, onTab: (ApixTab) -> Unit, isTv: Boolean = false, modifier: Modifier = Modifier) {
    // iOS keeps the tab bar at a fixed 11pt label / 20pt glyph regardless of system font size,
    // so the bar never grows like it did on phones with a large font scale.
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val labelSize = (11f / fontScale).sp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(com.apix.app.theme.ApixSkin.nav?.background ?: androidx.compose.ui.graphics.SolidColor(ApixSurface))
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NAV_TABS.forEach { spec ->
            val selected = spec.tab == current
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val nv = com.apix.app.theme.ApixSkin.nav
            val tint = if (selected || focused) (nv?.selected ?: ApixGold) else (nv?.item ?: ApixGray)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .clickable(interactionSource = interaction, indication = null) { onTab(spec.tab) }
                    .focusable(interactionSource = interaction)
                    .padding(top = 8.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(spec.icon, contentDescription = spec.label, tint = tint, modifier = Modifier.size(24.dp))
                Spacer(Modifier.height(4.dp))
                Text(
                    spec.label,
                    color = tint,
                    fontSize = labelSize,
                    lineHeight = labelSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Vertical navigation rail for landscape phones and TVs. Pinned to the right. */
@Composable
fun SideNav(current: ApixTab, onTab: (ApixTab) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.background(Color(0xFF0B0B0B)).padding(vertical = 16.dp, horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NAV_TABS.forEach { spec ->
            val selected = spec.tab == current
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val bg = when { selected -> ApixGold; focused -> Color(0xFF2A2A2A); else -> ApixSurface }
            val fg = if (selected) Color.Black else Color.White
            val border = when {
                focused -> ApixGold
                selected -> ApixGold.copy(alpha = 0.6f)
                else -> Color.Transparent
            }
            Surface(
                color = bg,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
                    .border(if (focused) 2.5.dp else if (selected) 1.5.dp else 0.dp, border, RoundedCornerShape(14.dp))
                    .clickable(interactionSource = interaction, indication = null) { onTab(spec.tab) }
                    .focusable(interactionSource = interaction),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(spec.icon, null, tint = fg)
                    Spacer(Modifier.width(12.dp))
                    Text(spec.label, color = fg, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}


/** "المزيد" button used at the end of a paged grid. */
@Composable
fun LoadMoreButton(loading: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
        if (loading) {
            CircularProgressIndicator(color = ApixGold, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
        } else {
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(containerColor = ApixGold, contentColor = Color.Black),
                shape = RoundedCornerShape(20.dp),
            ) {
                Icon(Icons.Default.ExpandMore, null)
                Spacer(Modifier.width(8.dp))
                Text("المزيد", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** A single episode row with a thumbnail and a play button. */
@Composable
fun EpisodeRow(episode: ApixEpisode, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(1f, label = "ep_scale")
    val border by animateColorAsState(if (focused) ApixGold else Color(0xFF262626), label = "ep_border")
    val borderWidth = if (focused) 2.5.dp else 1.dp
    val rowClick: () -> Unit = {
        if (episode.isLocked) {
            val dateMsg = if (episode.airDate.isNotBlank()) "موعد النزول: ${episode.airDate}" else "قريباً"
            android.widget.Toast.makeText(context, "الحلقة لم تنزل بعد ($dateMsg)", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            onPlay()
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = rowClick)
            .focusable(interactionSource = interaction)
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .border(borderWidth, border, RoundedCornerShape(16.dp))
            .background(ApixSurface2)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(width = 108.dp, height = 62.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color(0xFF1A1A1A)),
            contentAlignment = Alignment.Center,
        ) {
            if (episode.stillUrl.isNotBlank()) {
                AsyncImage(
                    model = episode.stillUrl,
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (episode.isLocked) {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "مقفلة", tint = ApixGold, modifier = Modifier.size(24.dp))
                }
            } else {
                Icon(Icons.Default.PlayArrow, null, tint = ApixGold)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${episode.number}. ${episode.title}",
                    color = Color.White, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (episode.isLocked) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (episode.airDate.isNotBlank()) "تنزل بتاريخ ${episode.airDate}" else "قريباً",
                        color = ApixGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (episode.overview.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(episode.overview, color = ApixGray, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (episode.duration.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(episode.duration, color = ApixGray, fontSize = 12.sp)
        }
    }
}


/**
 * Logos drawn by the app itself (no remote image) for the curated home cards:
 * Pixar, IMDb top rated and the Oscars. Same size/slot as the TMDB logos.
 */
@Composable
fun BuiltinStudioLogo(key: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (key) {
            "pixar" -> Row(verticalAlignment = Alignment.Bottom) {
                Text("P", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                // The famous lamp standing in for the "I".
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 1.dp)) {
                    Icon(Icons.Filled.Lightbulb, null, tint = Color(0xFFFFE082), modifier = Modifier.size(14.dp))
                    Box(Modifier.width(5.dp).height(18.dp).background(Color.White, RoundedCornerShape(2.dp)))
                }
                Text("XAR", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            "imdb_top" -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFF5C518)).padding(horizontal = 8.dp, vertical = 2.dp),
                ) { Text("IMDb", color = Color.Black, fontSize = 22.sp, fontWeight = FontWeight.Black) }
                Spacer(Modifier.width(6.dp))
                Text("TOP", color = Color(0xFFF5C518), fontSize = 18.sp, fontWeight = FontWeight.Black)
            }
            "oscar" -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.EmojiEvents, null, tint = Color(0xFFD4AF37), modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(4.dp))
                Text("OSCARS", color = Color(0xFFD4AF37), fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            }
            else -> Text(key.uppercase(), color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
    }
}
