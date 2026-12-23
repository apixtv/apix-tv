package com.apix.app.ui.Home.Movies.downloads

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.apix.app.player.VideoQualityPolicy
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ApixViewModel
import com.apix.app.ui.Home.Movies.data.DrmExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.SubtitleApiFallback
import com.apix.app.ui.Home.Movies.data.SubtitleData
import com.apix.app.ui.Home.Movies.ui.history.FocusIconButton
import com.apix.app.ui.Home.Movies.ui.history.HistoryDialogButton
import com.apix.app.ui.Home.Movies.ui.history.historyClicks
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold
import com.apix.app.ui.Home.Movies.ui.theme.ApixGray
import com.apix.app.ui.Home.Movies.ui.theme.ApixSurface2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

// ---------------------------------------------------------------------------- icon

/** Rounded stroke "arrow into tray" download icon (SVG path, 24x24). */
val DownloadIcon: ImageVector by lazy {
    ImageVector.Builder(name = "ApixDownload", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes("M12 3.5v11.5M7 10.5l5 5 5-5M4 16.5v1.5a2.5 2.5 0 0 0 2.5 2.5h11a2.5 2.5 0 0 0 2.5-2.5v-1.5"),
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
        .build()
}

// ------------------------------------------------------------- season/episode picker

/** Series: choose the season first, then the episode, then the download screen opens. */
@Composable
fun DownloadEpisodePicker(
    item: ApixItem,
    onPick: (season: Int, episode: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var season by remember(item.id) { mutableStateOf<Int?>(if (item.seasons.size == 1) item.seasons.first().number else null) }
    val seasonObj = item.seasons.firstOrNull { it.number == season }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ApixSurface2,
        title = {
            Text(
                if (seasonObj == null) "اختر الموسم للتحميل" else "اختر الحلقة • الموسم ${seasonObj.number}",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
            )
        },
        text = {
            if (item.seasons.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = ApixGold, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("جاري تحميل المواسم والحلقات…", color = ApixGray)
                }
            } else if (seasonObj == null) {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(item.seasons, key = { it.number }) { s ->
                        HistoryDialogButton("الموسم ${s.number}") { season = s.number }
                    }
                }
            } else {
                val episodes = seasonObj.episodes.filterNot { it.isLocked }
                if (episodes.isEmpty()) Text("لا توجد حلقات متاحة في هذا الموسم بعد", color = ApixGray)
                else LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(episodes, key = { it.id.ifBlank { "${it.season}_${it.number}" } }) { ep ->
                        HistoryDialogButton("الحلقة ${ep.number}") { onPick(seasonObj.number, ep.number) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            HistoryDialogButton(if (seasonObj != null && item.seasons.size > 1) "رجوع للمواسم" else "إلغاء", modifier = Modifier.width(150.dp)) {
                if (seasonObj != null && item.seasons.size > 1) season = null else onDismiss()
            }
        },
    )
}

// -------------------------------------------------------------- download source screen

private data class DownloadOption(
    val height: Int,
    val fps: Float?,
    val url: String,
    val variantUrl: String?,
    val type: String,
    val headers: Map<String, String>,
    val server: String,
) {
    val label: String get() = qualityLabel(height)
}

private fun qualityLabel(height: Int): String = when {
    height >= 2000 -> "4K"
    height >= 1400 -> "1440p"
    height > 0 -> "${height}p"
    else -> "دقة المصدر"
}

private fun isEnglish(sub: SubtitleData): Boolean {
    val code = sub.languageCode.orEmpty().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
    if (code == "en" || code == "eng" || code == "english") return true
    val name = (sub.originalName + " " + sub.nameSuffix).lowercase(Locale.ROOT)
    return name.contains("english") || name.contains("انجليز") || name.contains("إنجليز") || name.contains("انكليز")
}

private fun linkHeaders(link: ExtractorLink): Map<String, String> {
    val h = LinkedHashMap(link.headers)
    if (link.referer.isNotBlank() && h.keys.none { it.equals("Referer", true) }) h["Referer"] = link.referer
    return h
}

private fun downloadable(link: ExtractorLink): Boolean =
    link !is DrmExtractorLink && link.drmLicenseHeaders.isEmpty() &&
        (link.type == ExtractorLinkType.M3U8 || link.type == ExtractorLinkType.VIDEO) &&
        link.url.startsWith("http", true)

/**
 * Runs the same source engines the player uses (unchanged), collects every quality and the
 * Arabic/English subtitles, then lets the user pick a quality (4K first) to download.
 */
@Composable
fun DownloadSourceScreen(
    item: ApixItem,
    season: Int?,
    episode: Int?,
    vm: ApixViewModel,
    activity: Activity?,
    isTv: Boolean,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val context = LocalContext.current
    val engine = remember { OfflineDownloadEngine(context.applicationContext) }
    val isMovie = season == null && episode == null
    val downloadId = OfflineDownloadStore.idFor(item.id, season, episode)
    val all by OfflineDownloadStore.downloads.collectAsState()
    LaunchedEffect(Unit) { OfflineDownloadStore.ensureLoaded(context) }
    val existing = all.firstOrNull { it.id == downloadId }

    val options = remember { mutableStateListOf<DownloadOption>() }
    val subs = remember { mutableStateListOf<SubtitleData>() }
    var resolving by remember { mutableStateOf(true) }
    var subsSearching by remember { mutableStateOf(true) }
    var pending by remember { mutableStateOf<DownloadOption?>(null) }
    val device4K = remember { VideoQualityPolicy.supports4K(context) }

    // Notification permission (progress bar in the notifications). No storage permission is
    // needed: files are saved in the app's private storage, not the gallery.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun addOption(o: DownloadOption) {
        if (options.any { it.height == o.height }) {
            // Same quality from another server: keep the first, just fill a missing FPS.
            val i = options.indexOfFirst { it.height == o.height && it.fps == null }
            if (i >= 0 && o.fps != null) options[i] = options[i].copy(fps = o.fps)
            return
        }
        // Insert in place (highest first) instead of rebuilding the list, so rows already on
        // screen stay put and can be tapped while the other servers are still being checked.
        val rank = { d: DownloadOption -> if (d.height <= 0) -1 else d.height }
        val at = options.indexOfFirst { rank(it) < rank(o) }.let { if (it < 0) options.size else it }
        options.add(at, o)
    }

    LaunchedEffect(downloadId) {
        val seen = HashSet<String>()
        val outer = this
        try {
            vm.resolvePlaybackStreaming(
                item, season, episode,
                onLink = { link ->
                    if (downloadable(link) && seen.add(link.url)) outer.launch(Dispatchers.IO) {
                        val headers = linkHeaders(link)
                        val server = link.source.ifBlank { link.name }
                        if (link.type == ExtractorLinkType.M3U8) {
                            val variants = engine.probeHls(link.url, headers)
                            withContext(Dispatchers.Main) {
                                when {
                                    variants == null -> Unit // unreadable or DRM: not offered
                                    variants.isEmpty() -> addOption(DownloadOption(link.quality, null, link.url, null, "hls", headers, server))
                                    else -> variants.forEach { v ->
                                        val h = if (v.height > 0) v.height else link.quality
                                        addOption(DownloadOption(h, v.fps.takeIf { it > 0f }, link.url, v.url, "hls", headers, server))
                                    }
                                }
                            }
                        } else withContext(Dispatchers.Main) {
                            addOption(DownloadOption(link.quality, null, link.url, null, "file", headers, server))
                        }
                    }
                },
                onSub = { s -> outer.launch(Dispatchers.Main) { if (subs.none { it.url == s.url }) subs.add(s) } },
                cinemaOsActivity = activity,
            )
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        delay(1_500) // let the last manifest probes land
        resolving = false
        if (!SubtitleApiFallback.hasArabic(subs.toList())) {
            try {
                vm.rescueArabicSubtitles(item, season, episode) { s -> outer.launch(Dispatchers.Main) { if (subs.none { it.url == s.url }) subs.add(s) } }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        subsSearching = false
    }

    val arabic = subs.filter { SubtitleApiFallback.isArabic(it) }
    val english = subs.filter { !SubtitleApiFallback.isArabic(it) && isEnglish(it) }

    fun start(option: DownloadOption) {
        val ar = arabic.distinctBy { it.url }.take(3)
        val en = english.distinctBy { it.url }.take((3 - ar.size).coerceAtLeast(0))
        val picked = ar.mapIndexed { i, s ->
            PendingSubtitle(s.url, "عربي ${i + 1}${s.nameSuffix.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""}", "ar", s.mimeType, s.headers)
        } + en.mapIndexed { i, s -> PendingSubtitle(s.url, "English ${i + 1}", "en", s.mimeType, s.headers) }
        val ep = item.seasons.firstOrNull { it.number == season }?.episodes?.firstOrNull { it.number == episode }
        val entry = OfflineDownload(
            id = downloadId,
            itemId = item.id,
            tmdbId = item.tmdbId,
            title = item.title,
            kind = item.kind.name,
            isMovie = isMovie,
            season = season,
            episode = episode,
            episodeTitle = ep?.title.orEmpty(),
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            qualityLabel = option.label + (VideoQualityPolicy.formatFps(option.fps)?.let { " • $it" } ?: ""),
            qualityHeight = option.height,
            sourceUrl = option.url,
            sourceType = option.type,
            variantUrl = option.variantUrl,
            headers = option.headers,
            pendingSubtitles = picked,
        )
        // Remove an older copy (other quality / failed attempt) before downloading again.
        if (existing != null) OfflineDownloadStore.remove(context, existing.id)
        OfflineDownloadService.enqueue(context, entry)
        Toast.makeText(context, "بدأ التحميل • ${option.label} • ${picked.size} ترجمة", Toast.LENGTH_SHORT).show()
        onBack()
    }

    // Arabic subtitles are downloaded with the video automatically: when the user picks a
    // quality before any Arabic subtitle arrived, wait for the subtitle search (max ~25 s).
    LaunchedEffect(pending, subsSearching, arabic.size) {
        val p = pending ?: return@LaunchedEffect
        if (arabic.isNotEmpty() || !subsSearching) { pending = null; start(p) }
    }
    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        delay(25_000)
        if (pending == p) { pending = null; start(p) }
    }

    val themedSetup = com.apix.app.theme.themeFor("download.setup")
    if (themedSetup != null) {
        val optionId = { o: DownloadOption -> "${o.height}|${o.url}|${o.variantUrl}" }
        val offered = options.toList()
        com.apix.app.theme.ThemedAppScreen(themedSetup, "download.setup", mapOf("downloads" to mapOf(
            "title" to "تحميل",
            "work" to mapOf(
                "id" to item.id, "title" to item.title, "poster" to item.posterUrl.ifBlank { item.backdropUrl }, "backdrop" to item.backdropUrl.ifBlank { item.posterUrl },
                "isMovie" to isMovie, "kindText" to (if (isMovie) "فيلم" else "الموسم ${season ?: 1} • الحلقة ${episode ?: 1}"),
                "note" to "يُحفظ داخل التطبيق ويعمل بدون إنترنت",
            ),
            "existing" to mapOf(
                "has" to (existing?.status == DownloadStatus.COMPLETED), "id" to existing?.id.orEmpty(),
                "qualityLabel" to existing?.qualityLabel.orEmpty(),
                "text" to (existing?.takeIf { it.status == DownloadStatus.COMPLETED }?.let { "تم تحميله مسبقاً (${it.qualityLabel})" } ?: ""),
            ),
            "resolving" to resolving, "qualitiesText" to (if (resolving) "جاري جلب الدقات من المصادر…" else "${offered.size} دقة متاحة"),
            "qualities" to offered.map { o ->
                val fps = VideoQualityPolicy.formatFps(o.fps)
                mapOf(
                    "id" to optionId(o), "label" to o.label,
                    "detail" to listOfNotNull(if (o.height > 0) "${o.height}p" else null, fps).joinToString(" • ").ifBlank { "الدقة الأصلية للمصدر" },
                    "server" to o.server, "height" to o.height, "is4k" to (o.height >= 2000),
                    "warn" to (!device4K && VideoQualityPolicy.is4K(o.height)), "warnText" to VideoQualityPolicy.WARNING_4K,
                    "waiting" to (pending == o),
                )
            },
            "hasQualities" to offered.isNotEmpty(), "noSource" to (!resolving && offered.isEmpty()),
            "noSourceText" to "لم يتم العثور على مصدر قابل للتحميل لهذا العمل",
            "subsSearching" to subsSearching,
            "subsText" to (if (subsSearching) "جاري البحث عن الترجمة العربية…" else "تُحمّل تلقائياً مع الملف (حتى 3 ترجمات)"),
            "arabicCount" to arabic.size, "englishCount" to english.size,
            "noArabic" to (!subsSearching && arabic.isEmpty()), "noArabicText" to "لم تتوفر ترجمة عربية لهذا العمل حالياً؛ سيتم تحميل المتاح.",
            "waitingSubtitles" to (pending != null),
        )), mapOf(
            "navigation.back" to com.apix.app.theme.themeAct { onBack() },
            "downloads.openLibrary" to com.apix.app.theme.themeAct { onOpenDownloads() },
            "downloads.play" to com.apix.app.theme.themeAct { existing?.takeIf { it.status == DownloadStatus.COMPLETED }?.let { OfflinePlayerActivity.open(context, it.id) } },
            "downloads.start" to com.apix.app.theme.themeAct { a ->
                val o = offered.firstOrNull { optionId(it) == a["id"]?.toString() }
                if (o != null && pending == null) { if (arabic.isEmpty() && subsSearching) pending = o else start(o) }
            },
        ))
    } else
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                FocusIconButton(onClick = onOpenDownloads, contentDescription = "التحميلات") { tint ->
                    Icon(DownloadIcon, "التحميلات", tint = tint, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.weight(1f))
                Text("تحميل", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                Spacer(Modifier.width(8.dp))
                FocusIconButton(onClick = onBack, contentDescription = "رجوع") { tint ->
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = tint, modifier = Modifier.size(24.dp).scale(-1f, 1f))
                }
            }
        }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = item.posterUrl.ifBlank { item.backdropUrl }, contentDescription = item.title, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(64.dp).height(92.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1E1E1E)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(if (isMovie) "فيلم" else "الموسم ${season ?: 1} • الحلقة ${episode ?: 1}", color = ApixGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("يُحفظ داخل التطبيق ويعمل بدون إنترنت", color = ApixGray, fontSize = 12.sp)
                    }
                }
            }
            if (existing != null && existing.status == DownloadStatus.COMPLETED) {
                item {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF14261A)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("تم تحميله مسبقاً (${existing.qualityLabel})", color = Color(0xFF7CE38B), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        HistoryDialogButton("تشغيل", modifier = Modifier.width(110.dp), primary = true) { OfflinePlayerActivity.open(context, existing.id) }
                    }
                }
            }
            item { SectionTitle("الدقة", if (resolving) "جاري جلب الدقات من المصادر…" else "${options.size} دقة متاحة") }
            if (options.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().height(90.dp), contentAlignment = Alignment.Center) {
                        if (resolving) CircularProgressIndicator(color = ApixGold, strokeWidth = 2.5.dp)
                        else Text("لم يتم العثور على مصدر قابل للتحميل لهذا العمل", color = ApixGray)
                    }
                }
            }
            items(options, key = { "${it.height}|${it.url}|${it.variantUrl}" }) { o ->
                QualityRow(
                    option = o,
                    warn = !device4K && VideoQualityPolicy.is4K(o.height),
                    waiting = pending == o,
                    onClick = { if (pending == null) { if (arabic.isEmpty() && subsSearching) pending = o else start(o) } },
                )
            }
            item { SectionTitle("الترجمات", if (subsSearching) "جاري البحث عن الترجمة العربية…" else "تُحمّل تلقائياً مع الملف (حتى 3 ترجمات)") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SubChip("العربية", arabic.size, Modifier.weight(1f))
                    SubChip("English", english.size, Modifier.weight(1f))
                }
            }
            if (!subsSearching && arabic.isEmpty()) {
                item { Text("لم تتوفر ترجمة عربية لهذا العمل حالياً؛ سيتم تحميل المتاح.", color = ApixGray, fontSize = 12.sp) }
            }
        }
    }
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = ApixSurface2,
            title = { Text("جاري جلب الترجمة العربية", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = ApixGold, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("سيبدأ التحميل مع الترجمة خلال لحظات…", color = ApixGray)
                }
            },
            confirmButton = { HistoryDialogButton("ابدأ الآن", modifier = Modifier.width(120.dp), primary = true) { val p = pending; pending = null; if (p != null) start(p) } },
            dismissButton = { HistoryDialogButton("إلغاء", modifier = Modifier.width(100.dp)) { pending = null } },
        )
    }
}

@Composable
private fun SectionTitle(title: String, sub: String) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Text(sub, color = ApixGray, fontSize = 12.sp)
    }
}

@Composable
private fun SubChip(label: String, count: Int, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFF1A1A1A))
            .border(1.dp, if (count > 0) ApixGold.copy(alpha = 0.6f) else Color(0xFF333333), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(if (count > 0) "$count متاحة" else "—", color = if (count > 0) ApixGold else ApixGray, fontSize = 12.sp)
    }
}

@Composable
private fun QualityRow(option: DownloadOption, warn: Boolean, waiting: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || pressed
    val scale by animateFloatAsState(1f, label = "q_scale")
    val border by animateColorAsState(if (active) ApixGold else Color.White.copy(alpha = 0.10f), label = "q_border")
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .scale(scale)
            .clip(shape)
            .background(if (active) ApixGold.copy(alpha = 0.12f) else Color(0xFF141414))
            .border(if (active) 2.5.dp else 1.dp, border, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 64.dp, height = 40.dp).clip(RoundedCornerShape(12.dp))
                .background(if (option.height >= 2000) Brush.linearGradient(listOf(Color(0xFFB8860B), ApixGold)) else Brush.linearGradient(listOf(Color(0xFF2A2A2A), Color(0xFF1E1E1E)))),
            contentAlignment = Alignment.Center,
        ) {
            Text(option.label, color = if (option.height >= 2000) Color.Black else Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val fps = VideoQualityPolicy.formatFps(option.fps)
            Text(listOfNotNull(if (option.height > 0) "${option.height}p" else null, fps).joinToString(" • ").ifBlank { "الدقة الأصلية للمصدر" },
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(option.server, color = ApixGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (warn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = Color(0xFFFFC107), modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(VideoQualityPolicy.WARNING_4K, color = Color(0xFFFFC107), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (active) ApixGold else Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            if (waiting) CircularProgressIndicator(color = if (active) Color.Black else ApixGold, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            else Icon(DownloadIcon, "تحميل", tint = if (active) Color.Black else ApixGold, modifier = Modifier.size(20.dp))
        }
    }
}

// ------------------------------------------------------------------ downloads library

/** Settings → التحميلات: two tabs (أفلام / مسلسلات), poster cards, works offline. */
@Composable
fun DownloadsScreen(isTv: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineDownloadStore.ensureLoaded(context) }
    val all by OfflineDownloadStore.downloads.collectAsState()
    var tab by rememberSaveable { mutableStateOf(0) }
    var options by remember { mutableStateOf<OfflineDownload?>(null) }
    val shown = all.filter { if (tab == 0) it.isMovie else !it.isMovie }
        .sortedWith(compareBy<OfflineDownload> { it.title }.thenBy { it.season ?: 0 }.thenBy { it.episode ?: 0 })
        .let { list -> if (tab == 0) list.sortedByDescending { it.createdAt } else list }

    val themed = com.apix.app.theme.themeFor("downloads")
    if (themed != null) {
        val items = shown.map { e -> DownloadThemeData.entry(context, e) }
        com.apix.app.theme.ThemedAppScreen(themed, "downloads", mapOf("downloads" to mapOf(
            "title" to "التحميلات", "tab" to (if (tab == 0) "movies" else "series"),
            "tabs" to listOf(
                mapOf("id" to "movies", "label" to "أفلام", "count" to all.count { it.isMovie }, "selected" to (tab == 0)),
                mapOf("id" to "series", "label" to "مسلسلات", "count" to all.count { !it.isMovie }, "selected" to (tab == 1)),
            ),
            "items" to items, "count" to items.size, "hasItems" to items.isNotEmpty(), "empty" to items.isEmpty(), "total" to all.size,
            "emptyTitle" to (if (tab == 0) "لا توجد أفلام محمّلة" else "لا توجد حلقات محمّلة"),
            "emptyText" to "اضغط زر «تحميل» في صفحة أي عمل",
            "activeCount" to all.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED },
        )), mapOf(
            "navigation.back" to com.apix.app.theme.themeAct { onBack() },
            "downloads.setTab" to com.apix.app.theme.themeAct { a -> tab = if (a["id"]?.toString() == "series") 1 else 0 },
            "downloads.play" to com.apix.app.theme.themeAct { a -> all.firstOrNull { it.id == a["id"]?.toString() && it.status == DownloadStatus.COMPLETED }?.let { OfflinePlayerActivity.open(context, it.id) } },
            "downloads.openOptions" to com.apix.app.theme.themeAct { a -> options = all.firstOrNull { it.id == a["id"]?.toString() } },
            "downloads.retry" to com.apix.app.theme.themeAct { a -> all.firstOrNull { it.id == a["id"]?.toString() && it.status == DownloadStatus.FAILED }?.let { OfflineDownloadService.retry(context, it.id) } },
            "downloads.cancel" to com.apix.app.theme.themeAct { a -> all.firstOrNull { it.id == a["id"]?.toString() && (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED) }?.let { OfflineDownloadService.cancel(context, it.id) } },
            "downloads.delete" to com.apix.app.theme.themeAct { a ->
                all.firstOrNull { it.id == a["id"]?.toString() && it.status != DownloadStatus.DOWNLOADING && it.status != DownloadStatus.QUEUED }?.let {
                    OfflineDownloadStore.remove(context, it.id); Toast.makeText(context, "تم الحذف", Toast.LENGTH_SHORT).show()
                }
            },
        ))
    } else
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Text("التحميلات", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                Spacer(Modifier.width(8.dp))
                FocusIconButton(onClick = onBack, contentDescription = "رجوع") { tint ->
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = tint, modifier = Modifier.size(24.dp).scale(-1f, 1f))
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TabPill("أفلام", all.count { it.isMovie }, tab == 0) { tab = 0 }
            TabPill("مسلسلات", all.count { !it.isMovie }, tab == 1) { tab = 1 }
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(DownloadIcon, null, tint = ApixGold, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(if (tab == 0) "لا توجد أفلام محمّلة" else "لا توجد حلقات محمّلة", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("اضغط زر «تحميل» في صفحة أي عمل", color = ApixGray, fontSize = 12.sp)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = if (isTv) GridCells.Adaptive(380.dp) else GridCells.Adaptive(340.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.id }) { e ->
                    DownloadCard(
                        entry = e,
                        onClick = { if (e.status == DownloadStatus.COMPLETED) OfflinePlayerActivity.open(context, e.id) else options = e },
                        onLongPress = { options = e },
                    )
                }
            }
        }
    }
    options?.let { e ->
        AlertDialog(
            onDismissRequest = { options = null },
            containerColor = ApixSurface2,
            title = { Text(e.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (e.isSeriesEpisode) Text("الموسم ${e.season ?: 1} • الحلقة ${e.episode}", color = ApixGold)
                    e.error?.takeIf { e.status == DownloadStatus.FAILED }?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
                    if (e.status == DownloadStatus.COMPLETED)
                        HistoryDialogButton("تشغيل", primary = true) { options = null; OfflinePlayerActivity.open(context, e.id) }
                    if (e.status == DownloadStatus.FAILED)
                        HistoryDialogButton("إعادة المحاولة", primary = true) { options = null; OfflineDownloadService.retry(context, e.id) }
                    if (e.status == DownloadStatus.DOWNLOADING || e.status == DownloadStatus.QUEUED)
                        HistoryDialogButton("إلغاء التحميل", danger = true) { options = null; OfflineDownloadService.cancel(context, e.id) }
                    else
                        HistoryDialogButton("حذف التحميل مع الترجمة", danger = true) {
                            options = null
                            OfflineDownloadStore.remove(context, e.id)
                            Toast.makeText(context, "تم الحذف", Toast.LENGTH_SHORT).show()
                        }
                }
            },
            confirmButton = {},
            dismissButton = { HistoryDialogButton("إغلاق", modifier = Modifier.width(120.dp)) { options = null } },
        )
    }
}

@Composable
private fun TabPill(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(50),
        color = when { selected -> ApixGold; focused -> ApixGold.copy(alpha = 0.25f); else -> Color(0xFF1A1A1A) },
        modifier = Modifier.border(if (focused) 2.5.dp else 1.dp, if (focused || selected) ApixGold else Color(0xFF333333), RoundedCornerShape(50)),
    ) {
        Text("$label ($count)", color = if (selected) Color.Black else Color.White, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
    }
}

/** Same glass card as «آخر ما تم مشاهدته»: poster left, title/info/progress, round button right. */
@Composable
private fun DownloadCard(entry: OfflineDownload, onClick: () -> Unit, onLongPress: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val keyState = remember { mutableStateOf(0) }
    val scale by animateFloatAsState(1f, label = "dl_scale")
    val border by animateColorAsState(if (focused) ApixGold else Color.White.copy(alpha = 0.10f), label = "dl_border")
    val shape = RoundedCornerShape(22.dp)
    val context = LocalContext.current
    val watched = remember(entry.id, entry.status) { OfflineDownloadStore.position(context, entry.id) }
    val sub = buildString {
        if (entry.isSeriesEpisode) append("S${entry.season ?: 1} • E${entry.episode}") else append("فيلم")
        if (entry.qualityLabel.isNotBlank()) append(" • ${entry.qualityLabel}")
    }
    val statusText = when (entry.status) {
        DownloadStatus.COMPLETED -> "${OfflineDownloadStore.formatBytes(maxOf(entry.totalBytes, entry.downloadedBytes))} • ${entry.subtitles.size} ترجمة"
        DownloadStatus.DOWNLOADING -> "جاري التحميل ${(entry.progress * 100).toInt()}%" +
            (if (entry.totalBytes > 0) " • ${OfflineDownloadStore.formatBytes(entry.downloadedBytes)} / ${OfflineDownloadStore.formatBytes(entry.totalBytes)}" else "")
        DownloadStatus.QUEUED -> "في قائمة الانتظار"
        DownloadStatus.FAILED -> "فشل التحميل • اضغط مطولاً"
    }
    val bar = when (entry.status) {
        DownloadStatus.COMPLETED -> watched?.let { (p, d) -> if (d > 0) p.toFloat() / d else 0f } ?: 0f
        else -> entry.progress
    }.coerceIn(0f, 1f)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier.fillMaxWidth().height(104.dp)
                .historyClicks(interaction, onClick, onLongPress, keyState)
                .scale(scale)
                .clip(shape)
                .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.06f))))
                .border(if (focused) 2.5.dp else 1.dp, border, shape)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.fillMaxHeight().aspectRatio(1.25f).clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E1E)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
            ) {
                val local = entry.posterPath?.let { File(it) }?.takeIf { it.exists() }
                val model: Any? = local ?: entry.posterUrl.ifBlank { entry.backdropUrl }.ifBlank { null }
                if (model != null) AsyncImage(model = model, contentDescription = entry.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(entry.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(statusText, color = if (entry.status == DownloadStatus.FAILED) Color(0xFFFF8A80) else ApixGold.copy(alpha = 0.9f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))) {
                    if (bar > 0f) Box(
                        Modifier.fillMaxHeight().fillMaxWidth(bar.coerceAtLeast(0.03f)).clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(Color(0xFFB8860B), ApixGold))),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(if (focused) ApixGold else Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (focused) Color.Black else Color.White
                when (entry.status) {
                    DownloadStatus.COMPLETED -> Icon(Icons.Filled.PlayArrow, "تشغيل", tint = tint, modifier = Modifier.size(24.dp))
                    DownloadStatus.FAILED -> Icon(Icons.Filled.Refresh, "إعادة المحاولة", tint = tint, modifier = Modifier.size(22.dp))
                    else -> Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { entry.progress.coerceIn(0f, 1f) }, color = if (focused) Color.Black else ApixGold,
                            trackColor = Color.White.copy(alpha = 0.15f), strokeWidth = 2.5.dp, modifier = Modifier.size(34.dp))
                        Text("${(entry.progress * 100).toInt()}", color = tint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}



/** Plain data of one download for a theme's downloads screen. */
internal object DownloadThemeData {
    fun entry(context: android.content.Context, e: OfflineDownload): Map<String, Any?> {
        val watched = OfflineDownloadStore.position(context, e.id)
        val status = when (e.status) {
            DownloadStatus.COMPLETED -> "completed"; DownloadStatus.DOWNLOADING -> "downloading"
            DownloadStatus.QUEUED -> "queued"; DownloadStatus.FAILED -> "failed"
        }
        val statusText = when (e.status) {
            DownloadStatus.COMPLETED -> "${OfflineDownloadStore.formatBytes(maxOf(e.totalBytes, e.downloadedBytes))} • ${e.subtitles.size} ترجمة"
            DownloadStatus.DOWNLOADING -> "جاري التحميل ${(e.progress * 100).toInt()}%" +
                (if (e.totalBytes > 0) " • ${OfflineDownloadStore.formatBytes(e.downloadedBytes)} / ${OfflineDownloadStore.formatBytes(e.totalBytes)}" else "")
            DownloadStatus.QUEUED -> "في قائمة الانتظار"
            DownloadStatus.FAILED -> "فشل التحميل"
        }
        val watchedProgress = watched?.let { (p, d) -> if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f } ?: 0f
        return mapOf(
            "id" to e.id, "title" to e.title, "episodeTitle" to e.episodeTitle,
            "subtitle" to buildString {
                if (e.isSeriesEpisode) append("S${e.season ?: 1} • E${e.episode}") else append("فيلم")
                if (e.qualityLabel.isNotBlank()) append(" • ${e.qualityLabel}")
            },
            "episodeText" to (if (e.isSeriesEpisode) "S${e.season ?: 1} · E${e.episode}" else ""),
            "qualityLabel" to e.qualityLabel, "poster" to e.posterUrl.ifBlank { e.backdropUrl }, "backdrop" to e.backdropUrl.ifBlank { e.posterUrl },
            "status" to status, "statusText" to statusText,
            "isCompleted" to (e.status == DownloadStatus.COMPLETED), "isDownloading" to (e.status == DownloadStatus.DOWNLOADING),
            "isQueued" to (e.status == DownloadStatus.QUEUED), "isFailed" to (e.status == DownloadStatus.FAILED),
            "isActive" to (e.status == DownloadStatus.DOWNLOADING || e.status == DownloadStatus.QUEUED),
            "progress" to e.progress.coerceIn(0f, 1f), "progressText" to "${(e.progress * 100).toInt()}%",
            "watchedProgress" to watchedProgress, "hasWatched" to (watchedProgress > 0.01f),
            "error" to (e.error?.takeIf { e.status == DownloadStatus.FAILED }.orEmpty()),
            "subtitlesCount" to e.subtitles.size,
            "sizeText" to OfflineDownloadStore.formatBytes(maxOf(e.totalBytes, e.downloadedBytes)),
        )
    }
}
