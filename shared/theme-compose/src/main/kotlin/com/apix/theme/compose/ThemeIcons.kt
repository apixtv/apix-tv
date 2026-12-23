package com.apix.theme.compose

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack as MirroredOutlinedArrowBack
import androidx.compose.material.icons.automirrored.outlined.TrendingUp as MirroredOutlinedTrendingUp
import androidx.compose.material.icons.automirrored.outlined.VolumeDown as MirroredOutlinedVolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff as MirroredOutlinedVolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp as MirroredOutlinedVolumeUp
import androidx.compose.ui.graphics.vector.ImageVector

/** Catalogue icon name → Material glyph (same names on every platform; iOS maps to SF Symbols). */
internal object ThemeIcons {
    fun of(name: String): ImageVector? = IosIcons.of(name) ?: when (name) {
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
        "backOutline" -> Icons.AutoMirrored.Outlined.MirroredOutlinedArrowBack
        "closeOutline" -> Icons.Outlined.Close
        "playOutline" -> Icons.Outlined.PlayArrow
        "pauseOutline" -> Icons.Outlined.Pause
        "replay10Outline" -> Icons.Outlined.Replay10
        "forward10Outline" -> Icons.Outlined.Forward10
        "subtitlesOutline" -> Icons.Outlined.ClosedCaption
        "audioOutline" -> Icons.Outlined.GraphicEq
        "qualityOutline" -> Icons.Outlined.HighQuality
        "hdOutline" -> Icons.Outlined.Hd
        "aspectRatioOutline" -> Icons.Outlined.AspectRatio
        "moreOutline" -> Icons.Outlined.MoreHoriz
        "settingsOutline" -> Icons.Outlined.Settings
        "serverOutline" -> Icons.Outlined.Dns
        "tvOutline" -> Icons.Outlined.Tv
        "liveOutline" -> Icons.Outlined.LiveTv
        "movieOutline" -> Icons.Outlined.Movie
        "seriesOutline" -> Icons.Outlined.VideoLibrary
        "episodesOutline" -> Icons.Outlined.Subscriptions
        "pipOutline" -> Icons.Outlined.PictureInPictureAlt
        "lockOutline" -> Icons.Outlined.Lock
        "speedOutline" -> Icons.Outlined.Speed
        "infoOutline" -> Icons.Outlined.Info
        "hdrOutline" -> Icons.Outlined.HdrOn
        "searchOutline" -> Icons.Outlined.Search
        "homeOutline" -> Icons.Outlined.Home
        "favoriteOutline" -> Icons.Outlined.FavoriteBorder
        "historyOutline" -> Icons.Outlined.History
        "downloadOutline" -> Icons.Outlined.FileDownload
        "notificationsOutline" -> Icons.Outlined.Notifications
        "personOutline" -> Icons.Outlined.Person
        "starOutline" -> Icons.Outlined.StarBorder
        "gridOutline" -> Icons.Outlined.GridView
        "fullscreenOutline" -> Icons.Outlined.Fullscreen
        "fullscreenExit" -> Icons.Outlined.FullscreenExit
        "brightness" -> Icons.Outlined.LightMode
        "brightnessLow" -> Icons.Outlined.BrightnessLow
        "skipNextOutline" -> Icons.Outlined.SkipNext
        "playCircle" -> Icons.Outlined.PlayCircle
        "share" -> Icons.Outlined.Share
        "calendar" -> Icons.Outlined.CalendarMonth
        "sports" -> Icons.Outlined.SportsSoccer
        "anime" -> Icons.Outlined.AutoAwesome
        "theaters" -> Icons.Outlined.Theaters
        "explore" -> Icons.Outlined.Explore
        "menu" -> Icons.Outlined.Menu
        "apps" -> Icons.Outlined.Apps
        "radio" -> Icons.Outlined.Radio
        "news" -> Icons.Outlined.Newspaper
        "kids" -> Icons.Outlined.ChildCare
        "music" -> Icons.Outlined.MusicNote
        "globe" -> Icons.Outlined.Public
        "volumeOutline" -> Icons.AutoMirrored.Outlined.MirroredOutlinedVolumeUp
        "volumeOff" -> Icons.AutoMirrored.Outlined.MirroredOutlinedVolumeOff
        "volumeDown" -> Icons.AutoMirrored.Outlined.MirroredOutlinedVolumeDown
        "trending" -> Icons.AutoMirrored.Outlined.MirroredOutlinedTrendingUp
        else -> null
    }
}
