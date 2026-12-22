package com.apix.theme.compose

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

/** Catalogue icon name → Material glyph (same names on every platform; iOS maps to SF Symbols). */
internal object ThemeIcons {
    fun of(name: String): ImageVector? = when (name) {
        "back" -> Icons.AutoMirrored.Filled.ArrowBack
        "close" -> Icons.Filled.Close
        "play" -> Icons.Filled.PlayArrow
        "pause" -> Icons.Filled.Pause
        "replay10" -> Icons.Filled.Replay10
        "forward10" -> Icons.Filled.Forward10
        "skipNext" -> Icons.Filled.SkipNext
        "skipPrevious" -> Icons.Filled.SkipPrevious
        "subtitles" -> Icons.Filled.ClosedCaption
        "audio" -> Icons.Filled.Audiotrack
        "quality" -> Icons.Filled.HighQuality
        "hd" -> Icons.Filled.Hd
        "aspectRatio" -> Icons.Filled.AspectRatio
        "more" -> Icons.Filled.MoreHoriz
        "moreVert" -> Icons.Filled.MoreVert
        "settings" -> Icons.Filled.Settings
        "server" -> Icons.Filled.Dns
        "cast" -> Icons.Filled.Cast
        "tv" -> Icons.Filled.Tv
        "live" -> Icons.Filled.LiveTv
        "movie" -> Icons.Filled.Movie
        "series" -> Icons.Filled.VideoLibrary
        "episodes" -> Icons.Filled.VideoLibrary
        "pip" -> Icons.Filled.PictureInPictureAlt
        "lock" -> Icons.Filled.Lock
        "unlock" -> Icons.Filled.LockOpen
        "speed" -> Icons.Filled.Speed
        "info" -> Icons.Filled.Info
        "error" -> Icons.Filled.Error
        "retry" -> Icons.Filled.Refresh
        "hdr" -> Icons.Filled.HdrOn
        "search" -> Icons.Filled.Search
        "home" -> Icons.Filled.Home
        "favorite" -> Icons.Filled.Favorite
        "favoriteBorder" -> Icons.Filled.FavoriteBorder
        "history" -> Icons.Filled.History
        "download" -> Icons.Filled.Download
        "notifications" -> Icons.Filled.Notifications
        "person" -> Icons.Filled.Person
        "star" -> Icons.Filled.Star
        "check" -> Icons.Filled.Check
        "chevronStart" -> Icons.AutoMirrored.Filled.KeyboardArrowLeft
        "chevronEnd" -> Icons.AutoMirrored.Filled.KeyboardArrowRight
        "chevronUp" -> Icons.Filled.KeyboardArrowUp
        "chevronDown" -> Icons.Filled.KeyboardArrowDown
        "list" -> Icons.AutoMirrored.Filled.List
        "grid" -> Icons.Filled.GridView
        "filter" -> Icons.Filled.FilterList
        "sort" -> Icons.AutoMirrored.Filled.Sort
        "delete" -> Icons.Filled.Delete
        "add" -> Icons.Filled.Add
        "refresh" -> Icons.Filled.Refresh
        "language" -> Icons.Filled.Language
        "volume" -> Icons.AutoMirrored.Filled.VolumeUp
        "fullscreen" -> Icons.Filled.Fullscreen
        "palette" -> Icons.Filled.Palette
        "upload" -> Icons.Filled.Upload
        "timer" -> Icons.Filled.Timer
        "category" -> Icons.Filled.Category
        else -> null
    }
}
