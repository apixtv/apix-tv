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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold

/** «أعظم المنتجين»: round photo, Arabic name and English name, gold ring on focus. */
@Composable
fun CreatorCard(item: ApixItem, rank: Int? = null, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "creator_scale")
    val ring by animateColorAsState(if (focused) ApixGold else Color(0x33FFFFFF), label = "creator_ring")
    Column(
        modifier = modifier
            .width(118.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .scale(scale),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(104.dp).clip(CircleShape).background(Color(0xFF1C1C1C))
                    .border(if (focused) 3.dp else 1.dp, ring, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (item.posterUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.posterUrl, contentDescription = item.title,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape),
                    )
                } else {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(56.dp))
                }
            }
            if (rank != null) {
                Box(
                    Modifier.align(Alignment.BottomStart).size(28.dp).background(ApixGold, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text("$rank", color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title, color = if (focused) ApixGold else Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        if (item.subtitle.isNotBlank()) Text(
            item.subtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}
