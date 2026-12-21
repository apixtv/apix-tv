package com.apix.app.ui.Home.Movies.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apix.app.ui.Home.Movies.data.ApixGenre
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold

fun genreIcon(slug: String): ImageVector = when (slug) {
    "action" -> Icons.Filled.LocalFireDepartment
    "adventure" -> Icons.Filled.Explore
    "comedy" -> Icons.Filled.TheaterComedy
    "drama" -> Icons.Filled.Theaters
    "horror" -> Icons.Filled.Bloodtype
    "thriller" -> Icons.Filled.Psychology
    "scifi" -> Icons.Filled.RocketLaunch
    "fantasy" -> Icons.Filled.AutoAwesome
    "crime" -> Icons.Filled.LocalPolice
    "mystery" -> Icons.Filled.ManageSearch
    "romance" -> Icons.Filled.Favorite
    "animation" -> Icons.Filled.Animation
    "family" -> Icons.Filled.FamilyRestroom
    "history" -> Icons.Filled.HistoryEdu
    "war" -> Icons.Filled.MilitaryTech
    else -> Icons.Filled.Movie
}

/** Genre tile for "استكشف حسب التصنيف": vector artwork on the genre's gradient, gold focus. */
@Composable
fun GenreCard(genre: ApixGenre, onClick: () -> Unit, modifier: Modifier = Modifier, imageUrl: String? = null) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "genre_scale")
    val border by animateColorAsState(if (focused) ApixGold else Color(0x33FFFFFF), label = "genre_border")
    val icon = genreIcon(genre.slug)
    val start = Color(genre.colors.first)
    val end = Color(genre.colors.second)
    Box(
        modifier = modifier
            .size(width = 170.dp, height = 104.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(start, end)))
            .border(if (focused) 3.dp else 1.dp, border, RoundedCornerShape(20.dp)),
    ) {
        if (!imageUrl.isNullOrBlank()) {
            // A still from a popular film of this genre, darkened so the name stays readable,
            // with a light wash of the genre's colour.
            coil.compose.AsyncImage(
                model = imageUrl, contentDescription = genre.title,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(start.copy(alpha = 0.35f), Color.Transparent))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
        } else {
            // Large tilted artwork bleeding off the corner, plus a soft light glow behind it.
            Box(
                Modifier.align(Alignment.CenterEnd).offset(x = 26.dp).size(110.dp)
                    .background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)), CircleShape)
            )
            Icon(
                icon, contentDescription = null, tint = Color.White.copy(alpha = 0.30f),
                modifier = Modifier.align(Alignment.CenterEnd).offset(x = 18.dp, y = 10.dp).size(92.dp).rotate(-14f),
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Box(
                Modifier.size(34.dp).background(Color.Black.copy(alpha = 0.28f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = if (focused) ApixGold else Color.White, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.height(6.dp))
            Text(genre.title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
    }
}
