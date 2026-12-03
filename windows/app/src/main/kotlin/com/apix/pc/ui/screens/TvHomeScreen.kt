package com.apix.pc.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.apix.pc.data.*
import com.apix.pc.security.WindowsVault
import com.apix.pc.ui.AppViewModel
import com.apix.pc.ui.theme.Gold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val HubBg = Color(0xFF080A10)
private val HubPanel = Color(0xFF151B27)
private val HubText = Color(0xFFF4F5F8)
private val HubMuted = Color(0xFF9AA5B6)
private enum class HubTab(val label: String) {
    LIVE("مباشر"), MOVIES("أفلام"), SERIES("مسلسلات"), ANIME("أنمي"), FAVORITES("المفضلة"), IPTV("IPTV"), SETTINGS("الحساب")
}

/** 10-foot TV interface: horizontal rails, large remote-focus targets and keyboard navigation. */
@Composable
fun TvHomeScreen(vm: AppViewModel, onChannelClick: (Channel) -> Unit,
                 onPlayStream: (StreamConfig) -> Unit, onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    val api = remember { WindowsApixClient() }
    val xtream = remember { IptvXtreamClient() }
    var tab by remember { mutableStateOf(HubTab.LIVE) }
    var loading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var movies by remember { mutableStateOf(emptyList<TvMediaItem>()) }
    var series by remember { mutableStateOf(emptyList<TvMediaItem>()) }
    var anime by remember { mutableStateOf(emptyList<TvMediaItem>()) }
    var favorites by remember { mutableStateOf(emptyList<TvMediaItem>()) }
    var mediaSearch by remember { mutableStateOf("") }
    var selectedItem by remember { mutableStateOf<TvMediaItem?>(null) }
    var selectedSeason by remember { mutableStateOf("1") }
    var selectedEpisode by remember { mutableStateOf("1") }
    var sources by remember { mutableStateOf(emptyList<TvResolvedSource>()) }
    var showSources by remember { mutableStateOf(false) }

    var iptv by remember { mutableStateOf(readIptvAccount()) }
    var iptvHost by remember { mutableStateOf("") }
    var iptvUser by remember { mutableStateOf("") }
    var iptvPass by remember { mutableStateOf("") }
    var iptvName by remember { mutableStateOf("IPTV") }
    var iptvFormat by remember { mutableStateOf("m3u8") }
    var iptvCats by remember { mutableStateOf(emptyList<IptvCategory>()) }
    var iptvCatId by remember { mutableStateOf<String?>(null) }
    var iptvChannels by remember { mutableStateOf(emptyList<IptvChannel>()) }

    LaunchedEffect(vm.errorMsg.value) {
        vm.errorMsg.value?.takeIf { it.isNotBlank() }?.let { notice = it }
    }

    LaunchedEffect(Unit) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            runCatching { Triple(api.trending("movie"), api.trending("tv"), api.popularAnime()) }.getOrNull()
        }
        loaded?.let { movies = it.first; series = it.second; anime = it.third }
            ?: run { notice = "تعذّر تحميل مكتبة الأفلام. افحص تفعيل Movies وTIMPD وAniList." }
        iptv?.let { saved ->
            val cats = withContext(Dispatchers.IO) { runCatching { xtream.categories(saved) }.getOrNull() }
            if (cats != null) { iptvCats = cats; iptvCatId = cats.firstOrNull()?.id }
        }
        loading = false
    }
    LaunchedEffect(tab) {
        if (tab == HubTab.FAVORITES) {
            val rows = withContext(Dispatchers.IO) { runCatching { api.vipFavorites() }.getOrNull() }
            if (rows == null) {
                notice = "تعذر تحميل المفضلة. تحقق من كود VIP."
            } else {
                favorites = (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONObject(index) ?: return@mapNotNull null
                    val kind = when (row.optString("kind").uppercase()) {
                        "MOVIE" -> "movie"
                        "ANIME" -> "anime"
                        else -> "tv"
                    }
                    TvMediaItem(
                        row.optString("id"), row.optString("title"), row.optString("title"), kind,
                        row.optInt("tmdbId"), row.optString("imdbId"), row.optInt("aniListId"),
                        row.optString("poster"), row.optString("backdrop"), row.optString("overview"),
                        row.optString("year"), row.optString("rating"), row
                    )
                }
            }
        }
    }
    LaunchedEffect(iptv, iptvCatId) {
        val saved = iptv ?: return@LaunchedEffect
        iptvChannels = withContext(Dispatchers.IO) { runCatching { xtream.channels(saved, iptvCatId) }.getOrDefault(emptyList()) }
    }

    Column(Modifier.fillMaxSize().background(HubBg).padding(horizontal = 34.dp, vertical = 22.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("APiX", color = Gold, fontSize = 38.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(10.dp))
            Text("TV", color = HubText, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("WINDOWS · TV EDITION", color = HubMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(20.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(HubTab.entries) { entry -> HubButton(entry.label, tab == entry) { tab = entry } }
        }
        Spacer(Modifier.height(20.dp))
        notice?.let {
            Text(it, color = Color(0xFFFFDAD4), modifier = Modifier.fillMaxWidth()
                .background(Color(0xFF382626), RoundedCornerShape(10.dp)).padding(12.dp))
            Spacer(Modifier.height(12.dp))
        }
        when (tab) {
            HubTab.LIVE -> {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("قنوات APiX", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("${vm.channels.size} قناة", color = HubMuted)
                }
                Spacer(Modifier.height(14.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    items(vm.categories) { cat -> HubButton(cat.name, vm.selectedCategoryId.value == cat.id) { vm.selectedCategoryId.value = cat.id } }
                }
                Spacer(Modifier.height(18.dp))
                HubChannelRail(vm.channelsFor(vm.selectedCategoryId.value), onChannelClick)
                if (vm.channels.isEmpty()) HubEmpty("قائمة القنوات فارغة", "افحص WORKER_URL وCLOUD_URL ومفاتيح تشفير الحزمة والقناة.")
                vm.sideMenus.forEach { menu ->
                    if (menu.channels.isNotEmpty()) {
                        Spacer(Modifier.height(18.dp))
                        Text(menu.name, color = HubText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        HubChannelRail(menu.channels, onChannelClick)
                    }
                }
            }
            HubTab.MOVIES -> {
                Text("الأفلام", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubInput(mediaSearch, { mediaSearch = it }, "ابحث عن فيلم...", width = 520.dp)
                    HubAction("بحث", loading) {
                        scope.launch {
                            loading = true
                            runCatching { withContext(Dispatchers.IO) { api.search(mediaSearch, "movie") } }
                                .onSuccess { movies = it }.onFailure { notice = it.message }
                            loading = false
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                HubMediaRail(movies) { selectedItem = it; sources = emptyList(); showSources = false }
            }
            HubTab.SERIES -> {
                Text("المسلسلات", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HubInput(mediaSearch, { mediaSearch = it }, "ابحث عن مسلسل...", width = 520.dp)
                    HubAction("بحث", loading) {
                        scope.launch {
                            loading = true
                            runCatching { withContext(Dispatchers.IO) { api.search(mediaSearch, "tv") } }
                                .onSuccess { series = it }.onFailure { notice = it.message }
                            loading = false
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                HubMediaRail(series) { selectedItem = it; sources = emptyList(); showSources = false }
            }
            HubTab.ANIME -> {
                Text("الأنمي", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                HubInput(mediaSearch, { mediaSearch = it }, "تصفية الأنمي...")
                Spacer(Modifier.height(12.dp))
                HubMediaRail(anime.filter { mediaSearch.isBlank() || it.title.contains(mediaSearch, true) || it.originalTitle.contains(mediaSearch, true) }) {
                    selectedItem = it; sources = emptyList(); showSources = false
                }
            }
            HubTab.FAVORITES -> {
                Text("المفضلة", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                HubMediaRail(favorites) { selectedItem = it; sources = emptyList(); showSources = false }
            }
            HubTab.IPTV -> {
                if (iptv == null) {
                    Text("إضافة حساب Xtream Codes", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("بيانات السيرفر تُحفظ مشفرة محلياً بحماية Windows DPAPI.", color = HubMuted)
                    Spacer(Modifier.height(16.dp))
                    HubInput(iptvHost, { iptvHost = it }, "عنوان السيرفر https://host:port")
                    HubInput(iptvUser, { iptvUser = it }, "اسم المستخدم")
                    HubInput(iptvPass, { iptvPass = it }, "كلمة المرور", secret = true)
                    HubInput(iptvName, { iptvName = it }, "اسم السيرفر")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HubButton("HLS / M3U8", iptvFormat == "m3u8") { iptvFormat = "m3u8" }
                        HubButton("MPEG-TS", iptvFormat == "ts") { iptvFormat = "ts" }
                    }
                    HubAction("فحص الاتصال وحفظ السيرفر", loading) {
                        scope.launch {
                            loading = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching { xtream.validate(iptvHost, iptvUser, iptvPass, iptvName, iptvFormat) }
                            }
                            result.onSuccess { info ->
                                iptv = info; WindowsVault.put("iptv_account", encodeIptv(info))
                                iptvCats = withContext(Dispatchers.IO) { xtream.categories(info) }
                                iptvCatId = iptvCats.firstOrNull()?.id
                                notice = "تم الاتصال بسيرفر IPTV وحفظ الحساب."
                            }.onFailure { notice = it.message ?: "فشل الاتصال بالسيرفر" }
                            loading = false
                        }
                    }
                } else {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column {
                            Text(iptv!!.displayName, color = HubText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("${iptv!!.host}  •  ${iptv!!.username}", color = HubMuted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        HubButton("إزالة الحساب", false) { WindowsVault.remove("iptv_account"); iptv = null }
                    }
                    Spacer(Modifier.height(16.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        items(iptvCats) { cat -> HubButton(cat.name, iptvCatId == cat.id) { iptvCatId = cat.id } }
                    }
                    Spacer(Modifier.height(16.dp))
                    HubIptvRail(iptvChannels) { channel -> onPlayStream(xtream.stream(iptv!!, channel)) }
                }
            }
            HubTab.SETTINGS -> {
                Text("الحساب والإعدادات", color = HubText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                HubAction("فحص حساب VIP والأجهزة", loading) {
                    scope.launch {
                        loading = true
                        val info = withContext(Dispatchers.IO) { runCatching { api.vipAccount() }.getOrNull() }
                        if (info == null) notice = "تعذر جلب حساب VIP."
                        else notice = "الأجهزة: ${info.optInt("device_count")} / ${info.optInt("max_devices")} • الانتهاء: ${info.optString("expires_at")}"
                        loading = false
                    }
                }
                Spacer(Modifier.height(14.dp))
                HubAction("تحديث مكتبة الأفلام والمسلسلات والأنمي", loading) {
                    scope.launch {
                        loading = true
                        runCatching { withContext(Dispatchers.IO) { Triple(api.trending("movie"), api.trending("tv"), api.popularAnime()) } }
                            .onSuccess { movies = it.first; series = it.second; anime = it.third; notice = "تم تحديث المكتبة." }
                            .onFailure { notice = it.message }
                        loading = false
                    }
                }
                Spacer(Modifier.height(14.dp))
                HubAction("تسجيل الخروج من VIP", false) { WindowsVault.remove("vip_code"); onLogout() }
            }
        }
    }

    if (loading) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .18f)),
        contentAlignment = androidx.compose.ui.Alignment.Center) { CircularProgressIndicator(color = Gold, strokeWidth = 4.dp) }

    selectedItem?.let { item ->
        var localBusy by remember(item.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!localBusy) { selectedItem = null; showSources = false } },
            containerColor = HubPanel,
            title = { Text(item.title, color = HubText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.overview.take(230), color = HubMuted, fontSize = 13.sp)
                    if (item.kind != "movie") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubInput(selectedSeason, { selectedSeason = it.filter(Char::isDigit).take(2) }, "الموسم", width = 100.dp)
                        HubInput(selectedEpisode, { selectedEpisode = it.filter(Char::isDigit).take(3) }, "الحلقة", width = 100.dp)
                    }
                    HubAction("إضافة إلى المفضلة", false) {
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching { api.setFavorite(item, true) }.isSuccess
                            }
                            notice = if (saved) "تمت الإضافة إلى المفضلة." else "تعذر الإضافة. تحقق من VIP."
                            if (saved) favorites = (favorites.filterNot { it.id == item.id } + item)
                        }
                    }
                    if (showSources) {
                        if (sources.isEmpty()) HubEmpty("لم يتم العثور على مصدر", "افحص movieEngine3.workers في لوحة الإدارة.")
                        sources.forEach { source ->
                            HubAction("${source.label} ${if (source.quality > 0) "${source.quality}p" else ""}", false) {
                                val sub = source.subtitles.firstOrNull { it.language == "ar" }
                                    ?: source.subtitles.firstOrNull { it.language == "en" }
                                onPlayStream(source.stream.copy(
                                    subtitleUrl = sub?.url ?: source.stream.subtitleUrl,
                                    subtitleLanguage = sub?.language ?: source.stream.subtitleLanguage,
                                    customHeaders = source.stream.customHeaders.orEmpty() + sub?.headers.orEmpty()
                                ))
                                selectedItem = null
                            }
                        }
                    } else HubAction(if (localBusy) "جارٍ البحث..." else "البحث عن المصادر والترجمات", localBusy) {
                        scope.launch {
                            localBusy = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    val s = selectedSeason.toIntOrNull() ?: 1
                                    val e = selectedEpisode.toIntOrNull() ?: 1
                                    val found = api.resolveSources(item, if (item.kind == "movie") null else s,
                                        if (item.kind == "movie") null else e)
                                    val subs = api.subtitles(item, if (item.kind == "movie") null else s,
                                        if (item.kind == "movie") null else e,
                                        absoluteEpisode = if (item.kind == "anime") e else null,
                                        aniListEpisode = if (item.kind == "anime") e else null)
                                    found.map { it.copy(subtitles = (it.subtitles + subs).distinctBy { t -> "${t.language}|${t.url}" }) }
                                }
                            }
                            result.onSuccess { sources = it; showSources = true }
                                .onFailure { notice = it.message }
                            localBusy = false
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { if (!localBusy) { selectedItem = null; showSources = false } }) { Text("إغلاق", color = Gold) } }
        )
    }
}

@Composable
private fun HubButton(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(onClick, modifier = Modifier.height(52.dp).onFocusChanged { focused = it.isFocused }.focusable(),
        color = if (selected) Gold else if (focused) Color(0xFF354052) else HubPanel,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (selected) Gold else Color.White.copy(alpha = .1f))) {
        Box(Modifier.padding(horizontal = 22.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(label, color = if (selected) Color.Black else HubText, fontWeight = FontWeight.SemiBold)
        }
    }
}
@Composable
private fun HubAction(label: String, busy: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Button(onClick, enabled = !busy, modifier = Modifier.height(58.dp).onFocusChanged { focused = it.isFocused }.focusable(),
        colors = ButtonDefaults.buttonColors(containerColor = if (focused) Color(0xFFFFE4AA) else Gold, contentColor = Color.Black),
        shape = RoundedCornerShape(12.dp)) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
        else Text(label, fontWeight = FontWeight.Bold)
    }
}
@Composable
private fun HubInput(value: String, change: (String) -> Unit, hint: String, secret: Boolean = false,
                     width: androidx.compose.ui.unit.Dp = 650.dp) {
    OutlinedTextField(value, change, modifier = Modifier.width(width).heightIn(min = 58.dp),
        label = { Text(hint) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Gold, focusedLabelColor = Gold,
            focusedTextColor = HubText, unfocusedTextColor = HubText, cursorColor = Gold))
}
@Composable
private fun HubMediaRail(items: List<TvMediaItem>, select: (TvMediaItem) -> Unit) {
    if (items.isEmpty()) { HubEmpty("لا يوجد محتوى", "افحص تفعيل Movies وTIMPD أو AniList في لوحة الإدارة."); return }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(items) { item ->
            var focused by remember { mutableStateOf(false) }
            Surface(onClick = { select(item) }, modifier = Modifier.width(178.dp).height(292.dp)
                .onFocusChanged { focused = it.isFocused }.focusable(), color = HubPanel,
                shape = RoundedCornerShape(15.dp), border = BorderStroke(if (focused) 3.dp else 1.dp, if (focused) Gold else Color.White.copy(alpha = .08f))) {
                Column {
                    AsyncImage(item.poster, item.title, Modifier.fillMaxWidth().height(218.dp), contentScale = ContentScale.Crop)
                    Column(Modifier.padding(10.dp)) {
                        Text(item.title, color = HubText, fontWeight = FontWeight.Bold, maxLines = 2)
                        Text(listOf(item.year, item.rating).filter(String::isNotBlank).joinToString(" • "), color = HubMuted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
@Composable
private fun HubChannelRail(items: List<Channel>, click: (Channel) -> Unit) {
    if (items.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        items(items) { channel ->
            var focused by remember { mutableStateOf(false) }
            Surface(onClick = { click(channel) }, modifier = Modifier.width(220.dp).height(116.dp)
                .onFocusChanged { focused = it.isFocused }.focusable(), color = if (focused) Color(0xFF29364A) else HubPanel,
                shape = RoundedCornerShape(14.dp), border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Gold else Color.White.copy(alpha = .08f))) {
                Row(Modifier.padding(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    AsyncImage(channel.imageUrl, null, Modifier.size(62.dp), contentScale = ContentScale.Fit)
                    Spacer(Modifier.width(12.dp)); Text(channel.name, color = HubText, fontWeight = FontWeight.SemiBold, maxLines = 2)
                }
            }
        }
    }
}
@Composable
private fun HubIptvRail(items: List<IptvChannel>, click: (IptvChannel) -> Unit) {
    if (items.isEmpty()) { HubEmpty("لا توجد قنوات في هذا التصنيف", "اختر تصنيفاً آخر أو افحص السيرفر."); return }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        items(items) { channel ->
            var focused by remember { mutableStateOf(false) }
            Surface(onClick = { click(channel) }, modifier = Modifier.width(210.dp).height(110.dp)
                .onFocusChanged { focused = it.isFocused }.focusable(), color = if (focused) Color(0xFF29364A) else HubPanel,
                shape = RoundedCornerShape(14.dp), border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Gold else Color.White.copy(alpha = .08f))) {
                Row(Modifier.padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    AsyncImage(channel.icon, null, Modifier.size(54.dp), contentScale = ContentScale.Fit)
                    Spacer(Modifier.width(10.dp)); Text(channel.name, color = HubText, fontWeight = FontWeight.SemiBold, maxLines = 2)
                }
            }
        }
    }
}
@Composable
private fun HubEmpty(title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(26.dp)) {
        Text(title, color = HubText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp)); Text(hint, color = HubMuted, fontSize = 13.sp)
    }
}
private fun encodeIptv(info: IptvLoginInfo) = JSONObject().put("host", info.host).put("username", info.username)
    .put("password", info.password).put("displayName", info.displayName).put("format", info.format)
    .put("expiry", info.expiry ?: "").put("maxConnections", info.maxConnections)
    .put("activeConnections", info.activeConnections).toString()
private fun readIptv(): IptvLoginInfo? = runCatching {
    val o = JSONObject(WindowsVault.get("iptv_account") ?: return null)
    IptvLoginInfo(o.getString("host"), o.getString("username"), o.getString("password"), o.optString("displayName"),
        o.optString("format", "m3u8"), o.optString("expiry").takeIf(String::isNotBlank),
        o.optInt("maxConnections"), o.optInt("activeConnections"))
}.getOrNull()
