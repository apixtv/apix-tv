package com.apix.app.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.lifecycle.AndroidViewModel
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import com.apix.app.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.apix.app.iptv.M3uPlaylist
import com.apix.app.iptv.M3uPlaylistEngine
import com.apix.app.iptv.M3uLiveSource

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val cacheUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "com.apix.app.CACHE_UPDATED") refresh()
        }
    }

    private var originalCategories: List<Category> = emptyList()
    private var playlists: List<M3uPlaylist> = emptyList()
    private var importJob: kotlinx.coroutines.Job? = null

    private fun applyLiveSource(selectFirst: Boolean = false) {
        val state = _uiState.value
        val cats = playlists.firstOrNull { it.key == state.liveSourceId }?.let { M3uLiveSource.categories(it) }
            ?: originalCategories
        val selected = if (selectFirst) cats.firstOrNull()
            else cats.firstOrNull { it.id == state.selectedCategory?.id } ?: cats.firstOrNull()
        _uiState.update { it.copy(categories = cats, selectedCategory = selected,
            liveSources = listOf("app" to "APiX TV") + playlists.map { p -> p.key to p.title },
            isLoading = if (state.liveSourceId != "app") false else it.isLoading,
            error = if (state.liveSourceId != "app") null else it.error) }
    }

    fun selectLiveSource(id: String) {
        val previous = _uiState.value.liveSourceId
        _uiState.update { it.copy(liveSourceId = id) }
        runCatching {
            getApplication<Application>().getSharedPreferences("m3u_prefs", Context.MODE_PRIVATE)
                .edit().putString("active_live_source_id", id).apply()
        }
        applyLiveSource(true)
        if (id == "app" && previous != "app" && originalCategories.isEmpty()) {
            loadData()
        }
    }

    fun importPlaylist(title: String, input: String) {
        if (importJob?.isActive == true) return
        importJob = viewModelScope.launch {
            _uiState.update { it.copy(importingPlaylist = true, playlistMessage = "جارٍ تحميل القائمة…") }
            try {
                val result = M3uPlaylistEngine.loadPlaylist(getApplication(), title, input)
                if (result.isSuccess) {
                    playlists = withContext(Dispatchers.IO) { M3uPlaylistEngine.readPlaylists(getApplication()) }
                    selectLiveSource(M3uLiveSource.identity(M3uPlaylistEngine.normalizeUrl(input)))
                    _uiState.update { it.copy(playlistMessage = "تم استيراد ${result.getOrNull()?.size ?: 0} قناة") }
                } else {
                    _uiState.update { it.copy(playlistMessage = result.exceptionOrNull()?.message ?: "فشل تحميل القائمة") }
                }
            } finally { _uiState.update { it.copy(importingPlaylist = false) } }
        }
    }

    fun cancelPlaylistImport() { importJob?.cancel() }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _sideMenus = MutableStateFlow<Map<String, SideMenu>>(emptyMap())
    val sideMenus: StateFlow<Map<String, SideMenu>> = _sideMenus.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        ContextCompat.registerReceiver(
            app,
            cacheUpdateReceiver,
            IntentFilter("com.apix.app.CACHE_UPDATED"),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        viewModelScope.launch {
            playlists = withContext(Dispatchers.IO) { M3uPlaylistEngine.readPlaylists(getApplication()) }
            val savedSourceId = runCatching {
                getApplication<Application>().getSharedPreferences("m3u_prefs", Context.MODE_PRIVATE)
                    .getString("active_live_source_id", "app") ?: "app"
            }.getOrDefault("app")
            val validSourceId = if (savedSourceId == "app" || playlists.any { it.key == savedSourceId }) savedSourceId else "app"
            _uiState.update { it.copy(liveSourceId = validSourceId) }
            applyLiveSource()
            if (validSourceId == "app") {
                loadData()
            } else {
                _uiState.update { it.copy(isLoading = false, error = null) }
            }
        }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(cacheUpdateReceiver) }
        super.onCleared()
    }

    private fun loadData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                SupabaseRepository.ensureAnonymousAuth()
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "فشل المصادقة: ${e.message}") }
                return@launch
            }

            // Observe categories
            launch {
                SupabaseRepository.observeCategories().collect { cats ->
                    originalCategories = cats
                    _uiState.update { it.copy(isLoading = false, error = null) }
                    applyLiveSource()
                    categoryLogoUrls = cats.flatMap { c -> c.channels?.values?.map { it.imageUrl } ?: emptyList() }
                    preloadImages(categoryLogoUrls ?: emptyList())
                    syncLogos()
                }
            }

            // Observe side menus
            launch {
                SupabaseRepository.observeSideMenus().collect { menus ->
                    _sideMenus.value = menus
                    menuLogoUrls = menus.values.flatMap { m -> m.channels?.values?.map { it.imageUrl } ?: emptyList() }
                    preloadImages(menuLogoUrls ?: emptyList())
                    syncLogos()
                }
            }

            launch {
                SupabaseRepository.observeAppSettings().collect { settings ->
                    _uiState.update { state ->
                        state.copy(showSettingsSection = settings.showSettingsSection)
                    }
                }
            }
        }
    }

    /**
     * Pull-to-refresh + refresh button.
     * Re-fetches streams/links only. Images & names remain cached on disk.
     */
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                // Instant UI update from local cached changes
                val cachedCats = SupabaseRepository.getCachedCategories()
                if (cachedCats != null) {
                    originalCategories = cachedCats
                    _uiState.update { it.copy(error = null) }
                    applyLiveSource()
                }
                val cachedMenus = SupabaseRepository.getCachedSideMenus()
                if (cachedMenus != null) {
                    _sideMenus.value = cachedMenus
                }

                val cats = SupabaseRepository.observeCategories().firstOrNull()
                if (cats != null) {
                    originalCategories = cats
                    _uiState.update { it.copy(error = null) }
                    applyLiveSource()
                }
                val menus = SupabaseRepository.observeSideMenus().firstOrNull()
                if (menus != null) {
                    _sideMenus.value = menus
                }
                val settings = SupabaseRepository.observeAppSettings().firstOrNull()
                if (settings != null) {
                    _uiState.update { state ->
                        state.copy(showSettingsSection = settings.showSettingsSection)
                    }
                }
                kotlinx.coroutines.delay(400)
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    /** Warm Coil disk cache with all channel images so they render instantly & offline. */
    @Volatile private var categoryLogoUrls: List<String>? = null
    @Volatile private var menuLogoUrls: List<String>? = null

    /** Stores channel logos privately; only runs once both lists are known so pruning is safe. */
    private fun syncLogos() {
        val cats = categoryLogoUrls ?: return
        val menus = menuLogoUrls ?: return
        val ctx = getApplication<Application>().applicationContext
        viewModelScope.launch {
            runCatching { com.apix.app.util.ChannelLogoStore.sync(ctx, cats + menus) }
        }
    }

    private fun preloadImages(urls: List<String>) {
        val ctx = getApplication<Application>().applicationContext
        urls.filter { it.isNotEmpty() }.distinct().forEach { url ->
            val request = coil.request.ImageRequest.Builder(ctx)
                .data(url)
                .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                .build()
            coil.Coil.imageLoader(ctx).enqueue(request)
        }
    }

    fun selectCategory(category: Category) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun getVisibleChannels(): List<Channel> {
        val cat = _uiState.value.selectedCategory ?: return emptyList()
        return (cat.channels?.values ?: emptyList())
            .filter { !it.hidden }
            .sortedBy { it.sortOrder }
    }

    fun searchChannels(query: String): List<Channel> {
        if (query.isBlank()) return emptyList()
        val filter = query.lowercase().trim()
        val results = mutableListOf<Channel>()

        // Search main channels
        for (cat in _uiState.value.categories) {
            cat.channels?.values?.forEach { ch ->
                if (!ch.hidden && ch.name.lowercase().contains(filter)) {
                    results.add(ch)
                }
            }
        }

        // Search sub-channels
        for (menu in _sideMenus.value.values) {
            menu.channels?.values?.forEach { sc ->
                if (!sc.hidden && sc.name.lowercase().contains(filter)) {
                    results.add(Channel(
                        id = sc.id,
                        name = sc.name,
                        imageUrl = sc.imageUrl,
                        actionType = "direct_play",
                        stream = sc.stream,
                        androidStream = sc.androidStream,
                        androidActionType = sc.androidActionType,
                        forcedAspectRatio = sc.forcedAspectRatio,
                        lockAspectRatio = sc.lockAspectRatio,
                        useLocalProxy = sc.useLocalProxy
                    ))
                }
            }
        }

        return results
    }

    fun buildPlayerConfig(channel: Channel): PlayerConfig? {
        val config = PlayerConfig(title = channel.name, isLive = true)
        config.forcedAspectRatio = channel.forcedAspectRatio
        config.lockAspectRatio = channel.lockAspectRatio
        config.useLocalProxy = channel.useLocalProxy

        if (channel.androidStream?.url != null) {
            config.url = channel.androidStream!!.url!!
            config.actionType = channel.androidActionType
            config.webViewOrientation = channel.androidStream!!.webViewOrientation
            config.hybridPlayerType = when (channel.androidActionType) {
                "shaka_web" -> "shaka"
                "jw_web" -> "jw"
                else -> null
            }

            channel.androidStream!!.headers?.let { h ->
                // تعديل جراحي هنا: التقاط الريفيرر بجميع التسميات الممكنة
                val ref = h["referer"] ?: h["referrer"] ?: h["Referer"] ?: h["Referrer"]
                val ua = h["userAgent"] ?: h["useragent"] ?: h["User-Agent"]
                
                config.headers = PlayerHeaders(
                    userAgent = ua,
                    referer = ref,
                    cookie = h["cookie"] ?: h["Cookie"],
                    origin = h["origin"] ?: h["Origin"]
                )
            }

            val as_ = channel.androidStream!!
            val hasDrmConfig = as_.drmScheme != null || as_.drmKeyId != null ||
                    as_.drmKey != null || as_.drmClearKeyCombined != null ||
                    as_.drmLicenseUrl != null
            if (hasDrmConfig) {
                val scheme = as_.drmScheme ?: "clearkey"
                var keyId = as_.drmKeyId
                var key = as_.drmKey

                // Handle combined KID:KEY format
                if (as_.drmClearKeyMode == "combined" && as_.drmClearKeyCombined != null) {
                    val parts = as_.drmClearKeyCombined!!.split(":")
                    if (parts.size == 2) { keyId = parts[0]; key = parts[1] }
                }
                // Also handle KID:KEY pasted directly in keyId field
                if (key.isNullOrEmpty() && keyId != null && keyId.contains(":") && !keyId.contains("http")) {
                    val parts = keyId.split(":")
                    if (parts.size == 2 && parts[0].length >= 16 && parts[1].length >= 16) {
                        keyId = parts[0]; key = parts[1]
                    }
                }

                config.drm = PlayerDrm(
                    licenseUrl = as_.drmLicenseUrl,
                    scheme = scheme,
                    keyId = keyId,
                    key = key
                )
            }

            channel.androidStream!!.servers?.let { servers ->
                config.servers = servers
            }

            // New advanced fields
            channel.androidStream!!.customHeaders?.let { ch ->
                val map = mutableMapOf<String, String>()
                ch.forEach { h -> if (h.key != null && h.value != null) map[h.key!!] = h.value!! }
                if (map.isNotEmpty()) config.customHeaders = map
            }
            channel.androidStream!!.drmLicenseHeaders?.let { lh ->
                val map = mutableMapOf<String, String>()
                lh.forEach { h -> if (h.key != null && h.value != null) map[h.key!!] = h.value!! }
                if (map.isNotEmpty()) config.drmLicenseHeaders = map
            }
            config.backupUrl = channel.androidStream!!.backupUrl
            config.fallbackServers = channel.androidStream!!.fallbackServers
            config.audioSources = channel.androidStream!!.audioSources
            config.subtitleUrl = channel.androidStream!!.subtitleUrl
            config.dynamicApi = channel.androidStream!!.dynamicApi
            config.forcedAspectRatio = channel.androidStream!!.forcedAspectRatio
            config.lockAspectRatio = channel.androidStream!!.lockAspectRatio
            config.logoOverlay = channel.androidStream!!.logoOverlay
        } else if (channel.stream?.url != null) {
            config.url = channel.stream!!.url!!
            
            // نكتفي بـ referrer فقط لأن كلاس Stream لا يحتوي على referer
            val ref = channel.stream!!.referrer
            
            if (channel.stream!!.userAgent != null || ref != null) {
                config.headers = PlayerHeaders(
                    userAgent = channel.stream!!.userAgent,
                    referer = ref,
                    cookie = channel.stream!!.cookies
                )
            }
        }

        return if (config.url.isNotEmpty()) config else null
    }
}

data class UiState(
    val categories: List<Category> = emptyList(),
    val selectedCategory: Category? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val showSettingsSection: Boolean = true,
    val liveSourceId: String = "app",
    val liveSources: List<Pair<String, String>> = listOf("app" to "APiX TV"),
    val importingPlaylist: Boolean = false,
    val playlistMessage: String = "",
)
