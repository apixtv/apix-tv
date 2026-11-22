import { execFileSync } from "node:child_process";
import { existsSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { gunzipSync } from "node:zlib";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const partsDirectory = join(root, "android", "vega-engine-overlay.parts");
const marker = join(root, "android", ".vega-engine-overlay-applied");

if (existsSync(marker)) {
  console.log("APiX Vega overlay already applied in this workspace.");
  process.exit(0);
}

const parts = readdirSync(partsDirectory)
  .filter((name) => /^\d{2}\.b64$/.test(name))
  .sort();

if (parts.length !== 15) {
  throw new Error("Expected 15 Vega overlay parts, found " + parts.length + ": " + parts.join(", "));
}

const encoded = parts.map((name) => readFileSync(join(partsDirectory, name), "utf8").trim()).join("");
const patch = gunzipSync(Buffer.from(encoded, "base64"));
const patchText = patch.toString("utf8");
const changedPaths = patchText.split("\n").filter((line) => line.startsWith("diff --git "));
console.log("Vega overlay files (" + changedPaths.length + "): " + changedPaths.join(" | "));
if (patch.length < 100000 || !patchText.startsWith("diff --git ")) {
  throw new Error("Vega overlay payload is incomplete or invalid.");
}

const patchPath = join(tmpdir(), "apix-vega-engine-" + process.pid + ".patch");
writeFileSync(patchPath, patch);

try {
  execFileSync("git", ["apply", "--verbose", "--exclude=android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/UniversalExtractor.kt", "--exclude=supabase/functions/movie-gateway/index.ts", "--check", patchPath], { cwd: root, stdio: "inherit" });
  execFileSync("git", ["apply", "--whitespace=nowarn", "--exclude=android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/UniversalExtractor.kt", "--exclude=supabase/functions/movie-gateway/index.ts", patchPath], { cwd: root, stdio: "inherit" });
} catch (error) {
  throw new Error("Vega overlay could not be applied cleanly to this checkout. See git apply output.", { cause: error });
}

// The overlay originally referenced a Cronet coordinate that is not published
// as cronet-bundled. The Google Maven repository publishes the bundled artifact
// at 500.1.0; fail fast if the overlay unexpectedly changes its dependency.
const appGradlePath = join(root, "android", "app", "build.gradle");
let appGradle = readFileSync(appGradlePath, "utf8");
const unavailableCronet = "org.chromium.net:cronet-bundled:143.7445.0";
const publishedCronet = "org.chromium.net:cronet-bundled:500.1.0";
if (appGradle.includes(unavailableCronet)) {
  appGradle = appGradle.replace(unavailableCronet, publishedCronet);
  writeFileSync(appGradlePath, appGradle);
  console.log("Corrected Cronet dependency to published Google Maven version 500.1.0.");
} else if (!appGradle.includes(publishedCronet)) {
  throw new Error("Vega overlay does not contain the expected published Cronet dependency.");
}


function replaceExactly(relativePath, before, after, label) {
  const path = join(root, relativePath);
  let source = readFileSync(path, "utf8");
  if (source.includes(after)) {
    console.log("Compile fix already present: " + label);
    return;
  }
  if (!source.includes(before)) {
    throw new Error("Expected source fragment not found while applying compile fix: " + label);
  }
  source = source.replace(before, after);
  writeFileSync(path, source);
  console.log("Applied Kotlin compile fix: " + label);
}

// Kotlin/OkHttp compatibility fixes discovered by the first real Android compile.
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/CronetProviderTransport.kt",
  'import okhttp3.Cookie\n',
  'import okhttp3.Cookie\nimport okhttp3.HttpUrl.Companion.toHttpUrlOrNull\n',
  "OkHttp URL parsing extension import"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/CronetProviderTransport.kt",
  "Cookie.parseAll(currentUrl, setCookies)",
  'Cookie.parseAll(currentUrl, okhttp3.Headers.Builder().apply { setCookies.forEach { add("Set-Cookie", it) } }.build())',
  "Cookie.parseAll Headers argument"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/CronetProviderTransport.kt",
  "okhttp3.HttpUrl.parse(BuildConfig.WORKER_URL)",
  "BuildConfig.WORKER_URL.toHttpUrlOrNull()",
  "OkHttp HttpUrl parser"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRuntime.kt",
  "import kotlin.coroutines.CancellableContinuation",
  "import kotlinx.coroutines.CancellableContinuation",
  "CancellableContinuation package"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  '    // Surface Vega intro/recap/ending markers in the actual native player. The selected\n    // quality owns its intervals, so switching servers never applies another stream\'s markers.\n',
  '    var resolvedConfig by remember { mutableStateOf(config) }\n\n    // Surface Vega intro/recap/ending markers in the actual native player. The selected\n    // quality owns its intervals, so switching servers never applies another stream\'s markers.\n',
  "Declare resolved player config before skip-marker state"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "val downloaded = withContext(Dispatchers.IO) {",
  "val downloaded: ByteArray = withContext(Dispatchers.IO) {",
  "Declare downloaded Widevine certificate as ByteArray using the block result"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "downloaded.toString(Charsets.US_ASCII)",
  "String(downloaded, Charsets.US_ASCII)",
  "Convert Widevine certificate bytes to ASCII text"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "var redirects = 0\n        while (true) {",
  "var redirects = 0\n        var downloadedBytes: ByteArray? = null\n        while (downloadedBytes == null) {",
  "Make certificate download loop return a concrete ByteArray"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "return@withContext bytes",
  "downloadedBytes = bytes",
  "Store successful Widevine response bytes before leaving the loop"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt",
  "            }\n        }\n    }\n    val certificate = if (drm.base64Certificate) {",
  "            }\n        }\n        downloadedBytes ?: throw java.io.IOException(\"Widevine certificate response did not produce bytes\")\n    }\n    val certificate = if (drm.base64Certificate) {",
  "Return downloaded certificate bytes as withContext result"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderManifest.kt",
  `        require(entries.size <= MAX_MANIFEST_ENTRIES) { "Vega manifest exceeds the supported entry limit" }
        return entries.asSequence()`,
  `        require(entries.size <= MAX_MANIFEST_ENTRIES) { "Vega manifest exceeds the supported entry limit" }
        require(entries.filter { includeDisabled || !it.disabled }.all { it.value.matches(validId) }) { "Vega provider identifier contains unsafe characters" }
        return entries.asSequence()`,
  "Reject unsafe enabled provider identifiers instead of silently dropping them"
);
// Android status notification for the archive download. The message is intentionally
// generic: extension/provider names are never displayed in the notification shade.
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixViewModel.kt",
  "class ApixViewModel(app: Application) : AndroidViewModel(app) {",
  `internal object VegaExtensionDownloadNotification {
    private const val CHANNEL_ID = "vega_extension_download"
    private const val NOTIFICATION_ID = 7403

    fun downloading(context: android.content.Context) = post(context, "جارٍ تحميل الإضافات", true)
    fun completed(context: android.content.Context) = post(context, "اكتمل تحميل الإضافات", false)
    fun failed(context: android.content.Context) = post(context, "تعذر تحميل الإضافات", false)

    private fun post(context: android.content.Context, message: String, ongoing: Boolean) {
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val manager = context.getSystemService(android.app.NotificationManager::class.java) ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_ID, "تحميل الإضافات",
                    android.app.NotificationManager.IMPORTANCE_LOW,
                ).apply { description = "حالة تجهيز مصادر المشاهدة" },
            )
        }
        val notification = androidx.core.app.NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.apix.app.R.mipmap.ic_launcher)
            .setContentTitle("APiX TV")
            .setContentText(message)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setProgress(0, 0, ongoing)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}

class ApixViewModel(app: Application) : AndroidViewModel(app) {`,
  "Add one generic Android notification for Vega archive preparation"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixViewModel.kt",
  `        // Download/cache the single Vega provider archive in the background at startup.
        // Playback can then start from the local snapshot without serial source downloads.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                com.apix.app.ui.Home.Movies.engine.VegaProviderEngine(app.applicationContext)
                    .prepare { label -> android.util.Log.i("VegaBootstrap", label) }
            }.onFailure { android.util.Log.w("VegaBootstrap", "Provider archive preparation failed", it) }
        }`,
  `        // Initial installation is scheduled by ApixShell after the notification-permission check.`,
  "Schedule background Engine 3 downloads through the notification-aware WorkManager"
);




// Vega repository validation and playback grouping fixes.

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRepository.kt",
  "internal class VegaProviderRepository(context: Context) {",
  `internal class VegaProviderRepository(
    context: Context,
    private val fixedConfig: VegaSourcesConfig? = null,
) {
    val sourceRepositoryUrl: String
        get() = fixedConfig?.repositoryUrl ?: "https://github.com/Zenda-Cross/vega-providers"
    val sourceIdentity: String = Integer.toHexString(sourceRepositoryUrl.lowercase().hashCode())`,
  "Give each Vega repository a stable identity"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRepository.kt",
  `    private val root = File(appContext.filesDir, CACHE_DIR)`,
  `    private val root = File(
        appContext.filesDir,
        if (sourceRepositoryUrl.trimEnd('/').equals("https://github.com/Zenda-Cross/vega-providers", true))
            CACHE_DIR else "$CACHE_DIR-$sourceIdentity",
    )`,
  "Keep separate local caches for each configured Vega repository"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRepository.kt",
  "val config = MovieGateway(appContext).refreshConfigIfStale().vegaSources",
  "val config = fixedConfig ?: MovieGateway(appContext).refreshConfigIfStale().vegaSources",
  "Use the repository URL supplied by Engine 3 for each independent cache"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `internal class VegaProviderEngine(context: Context) {
    private val appContext = context.applicationContext
    private val repository = VegaProviderRepository(appContext)`,
  `internal class VegaProviderEngine(
    context: Context,
    private val repositoryOverride: VegaProviderRepository? = null,
    private val sharedProviderSemaphore: Semaphore? = null,
) {
    private val appContext = context.applicationContext
    private val repository = repositoryOverride ?: VegaProviderRepository(appContext)`,
  "Allow a dedicated Vega engine instance for each GitHub repository"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `    data class Summary(
        val providersTotal: Int,
        val providersAttempted: Int,
        val providersWithLinks: Int,
        val emittedLinks: Int,
        val reports: List<ProviderResult>,
    )

    suspend fun prepare(onProgress: (String) -> Unit = {}): VegaProviderRepository.Snapshot =
        repository.ensureReady(onProgress = onProgress)`,
  `    data class Summary(
        val providersTotal: Int,
        val providersAttempted: Int,
        val providersWithLinks: Int,
        val emittedLinks: Int,
        val reports: List<ProviderResult>,
    )

    data class RepositoryInstallResult(
        val repositoryUrl: String,
        val snapshot: VegaProviderRepository.Snapshot? = null,
        val error: String? = null,
    )

    private suspend fun configuredRepositories(): List<VegaProviderRepository> {
        repositoryOverride?.let { return listOf(it) }
        val config = MovieGateway(appContext).refreshConfigIfStale().vegaSources
        return config.repositoryConfigs().map { repoConfig ->
            VegaProviderRepository(appContext, repoConfig)
        }
    }

    suspend fun prepareAll(
        forceRefresh: Boolean = false,
        onProgress: (String) -> Unit = {},
    ): List<RepositoryInstallResult> {
        val repositories = try {
            configuredRepositories()
        } catch (error: Exception) {
            return listOf(RepositoryInstallResult(
                repositoryUrl = repositoryOverride?.sourceRepositoryUrl ?: "محرك المصادر 3",
                error = error.message ?: error.javaClass.simpleName,
            ))
        }
        return repositories.map { source ->
            try {
                RepositoryInstallResult(
                    repositoryUrl = source.sourceRepositoryUrl,
                    snapshot = source.ensureReady(forceRefresh = forceRefresh, onProgress = onProgress),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "Vega repository download failed: \${source.sourceRepositoryUrl}", error)
                RepositoryInstallResult(
                    repositoryUrl = source.sourceRepositoryUrl,
                    error = (error.message ?: error.javaClass.simpleName).take(240),
                )
            }
        }
    }

    suspend fun prepare(onProgress: (String) -> Unit = {}): VegaProviderRepository.Snapshot {
        val results = prepareAll(onProgress = onProgress)
        return results.mapNotNull { it.snapshot }.firstOrNull()
            ?: throw java.io.IOException(results.mapNotNull { it.error }.joinToString(" | ").ifBlank { "لم يتم تثبيت أي مستودع Vega" })
    }`,
  "Download all configured Vega repositories and return the actual installed provider inventory"
);

// Keep the current single-repository resolver as an internal worker; the public resolver
// fans out across repositories but uses one shared provider semaphore for the whole task.
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  "    suspend fun resolve(\n",
  "    private suspend fun resolveSingle(\n",
  "Separate one-repository resolution from the multi-repository entry point"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `    private suspend fun resolveSingle(
        item: ApixItem,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSub: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
    ): Summary = coroutineScope {`,
  `    suspend fun resolve(
        item: ApixItem,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSub: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
    ): Summary = coroutineScope {
        val sources = runCatching { configuredRepositories() }.getOrDefault(emptyList())
        val semaphore = Semaphore(MAX_CONCURRENT_PROVIDERS)
        val jobs = sources.map { source ->
            async(Dispatchers.IO) {
                try {
                    VegaProviderEngine(appContext, source, semaphore).resolveSingle(
                        item, season, episode, onLink, onSub, onProgress,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    Summary(
                        providersTotal = 0,
                        providersAttempted = 0,
                        providersWithLinks = 0,
                        emittedLinks = 0,
                        reports = listOf(ProviderResult(
                            provider = source.sourceRepositoryUrl,
                            status = "error",
                            detail = (error.message ?: error.javaClass.simpleName).take(240),
                        )),
                    )
                }
            }
        }
        val summaries = jobs.map { it.await() }
        Summary(
            providersTotal = summaries.sumOf { it.providersTotal },
            providersAttempted = summaries.sumOf { it.providersAttempted },
            providersWithLinks = summaries.sumOf { it.providersWithLinks },
            emittedLinks = summaries.sumOf { it.emittedLinks },
            reports = summaries.flatMap { it.reports },
        )
    }

    private suspend fun resolveSingle(
        item: ApixItem,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
        onSub: (SubtitleData) -> Unit,
        onProgress: (String) -> Unit = {},
    ): Summary = coroutineScope {`,
  "Run every configured Vega repository while sharing one global concurrency limit"
);







replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderRepository.kt",
  "val incomplete = descriptors.filter { it.role == ProviderRole.PARTIAL }",
  "val incomplete = descriptors.filter { !it.disabled && it.role == ProviderRole.PARTIAL }",
  "Do not reject a valid archive because of disabled legacy partial providers"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  "val sourceName = stream.optString(\"server\").ifBlank { provider.displayName }",
  `val backendServerName = stream.optString("server").ifBlank { provider.displayName }
                    val sourceName = provider.displayName`,
  "Use the original Vega extension name as its APiX server"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `                    val streamTags = stream.optJSONArray("tags").stringList()
                    val skipIntervals = parseSkipIntervals(stream.optJSONArray("skip"))
                    val extractor = createLink(provider, sourceName, url, streamType, quality, headers, drm, streamTags, skipIntervals)`,
  `                    val streamTags = stream.optJSONArray("tags").stringList()
                    val qualityText = stream.optString("quality").ifBlank { stream.optString("tag") }
                    val variantName = listOfNotNull(
                        qualityText.takeIf { it.isNotBlank() },
                        backendServerName.takeIf { it.isNotBlank() && !it.equals(provider.displayName, true) },
                        streamTags.joinToString(" · ").takeIf { it.isNotBlank() },
                    ).distinct().joinToString(" • ").ifBlank { provider.displayName }
                    val audioArray = stream.optJSONArray("audioSources") ?: stream.optJSONArray("audio")
                    val audioSources = if (audioArray == null) {
                        emptyList<com.apix.app.ui.Home.Movies.data.ExtractorAudioSource>()
                    } else {
                        buildList {
                            for (audioIndex in 0 until audioArray.length()) {
                                val audio = audioArray.optJSONObject(audioIndex) ?: continue
                                val rawAudioUrl = audio.optString("url")
                                    .ifBlank { audio.optString("link") }
                                    .ifBlank { audio.optString("uri") }
                                val audioUrl = resolveHttpUrl(url, rawAudioUrl) ?: continue
                                add(com.apix.app.ui.Home.Movies.data.ExtractorAudioSource(
                                    name = audio.optString("name").ifBlank {
                                        audio.optString("language").ifBlank { "Audio \${audioIndex + 1}" }
                                    },
                                    url = audioUrl,
                                ))
                            }
                        }
                    }
                    val skipIntervals = parseSkipIntervals(stream.optJSONArray("skip"))
                    val extractor = createLink(provider, sourceName, variantName, url, streamType, quality, headers, drm, streamTags, skipIntervals)
                    extractor.audioSources = audioSources`,
  "Keep each extension as one server while preserving its stream qualities and audio tracks"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `                                        sourceName = sourceName,
                                        url = extracted.url,`,
  `                                        sourceName = sourceName,
                                        variantName = variantName,
                                        url = extracted.url,`,
  "Retain the per-stream variant label for resolved hoster links"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  "link.audioSources = extracted.audioSources",
  "link.audioSources = audioSources.ifEmpty { extracted.audioSources }",
  "Preserve the Vega stream audio tracks after protected host resolution"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `                                } else extracted.apply {
                                    sourceId = "vega:\${provider.value}:\${sourceName.lowercase(Locale.ROOT)}"
                                    tags = streamTags
                                    this.skipIntervals = skipIntervals
                                }`,
  `                                } else ExtractorLink(provider.displayName, variantName, extracted.url, extracted.type).apply {
                                    sourceId = "vega:\${provider.value}"
                                    this.quality = extracted.quality.takeIf { it > 0 } ?: quality
                                    this.headers = extracted.headers
                                    referer = extracted.referer
                                    playerType = extracted.playerType
                                    backupUrl = extracted.backupUrl
                                    subtitleUrl = extracted.subtitleUrl
                                    this.audioSources = audioSources.ifEmpty { extracted.audioSources }
                                    forcedAspectRatio = extracted.forcedAspectRatio
                                    lockAspectRatio = extracted.lockAspectRatio
                                    webViewOrientation = extracted.webViewOrientation
                                    drmLicenseHeaders = extracted.drmLicenseHeaders
                                    sourceSubtitleTracks = extracted.sourceSubtitleTracks
                                    tags = (extracted.tags + streamTags).distinct()
                                    this.skipIntervals = extracted.skipIntervals.ifEmpty { skipIntervals }
                                }`,
  "Keep resolved links under the extension server and preserve their playback metadata"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `    private fun createLink(
        provider: VegaProviderRepository.Provider,
        sourceName: String,
        url: String,`,
  `    private fun createLink(
        provider: VegaProviderRepository.Provider,
        sourceName: String,
        variantName: String,
        url: String,`,
  "Separate Vega server display name from the stream variant label"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  "DrmExtractorLink(sourceName, sourceName, url, type)",
  "DrmExtractorLink(sourceName, variantName, url, type)",
  "Use the Vega stream variant label for DRM links"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  "else ExtractorLink(sourceName, sourceName, url, type)",
  "else ExtractorLink(sourceName, variantName, url, type)",
  "Use the Vega stream variant label for clear links"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `        link.sourceId = "vega:\${provider.value}:\${sourceName.lowercase(Locale.ROOT)}"`,
  `        link.sourceId = "vega:\${provider.value}"`,
  "Give each Vega extension exactly one stable APiX server identity"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `        val totalLinks = AtomicInteger(0)
        val semaphore = Semaphore(MAX_CONCURRENT_PROVIDERS)`,
  `        val totalLinks = AtomicInteger(0)
        val semaphore = sharedProviderSemaphore ?: Semaphore(MAX_CONCURRENT_PROVIDERS)`,
  "Share the global provider concurrency limit across all source repositories"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `sourceId = "vega:\${provider.value}"`,
  `sourceId = "vega:\${repository.sourceIdentity}:\${provider.value}"`,
  "Scope server IDs to the GitHub repository containing the extension"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/engine/VegaProviderEngine.kt",
  `link.sourceId = "vega:\${provider.value}"`,
  `link.sourceId = "vega:\${repository.sourceIdentity}:\${provider.value}"`,
  "Scope direct server IDs to the GitHub repository containing the extension"
);


replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/player/ApixUnifiedPlayback.kt",
  `                val dedupeKey = listOf(
                    key, link.url,
                    link.headers.toSortedMap().entries.joinToString("&") { "\${it.key}=\${it.value}" },
                    link.playerType,
                    (link as? DrmExtractorLink)?.let { drm -> listOf(drm.scheme, drm.kid, drm.key, drm.licenseUrl, drm.clearKeys).joinToString(":") }.orEmpty(),
                ).joinToString("|")`,
  `                val dedupeKey = listOf(
                    key,
                    link.url,
                    link.headers.toSortedMap().entries.joinToString("&") { "\${it.key}=\${it.value}" },
                    link.playerType,
                    link.tags.sorted().joinToString(","),
                    link.audioSources.sortedBy { it.url.orEmpty().lowercase(Locale.ROOT) }
                        .joinToString(",") { "\${it.name.orEmpty()}:\${it.url.orEmpty()}" },
                    (link as? DrmExtractorLink)?.let { drm -> listOf(drm.scheme, drm.kid, drm.key, drm.licenseUrl, drm.clearKeys).joinToString(":") }.orEmpty(),
                ).joinToString("|")`,
  "Keep same-URL links with distinct audio tracks and tags instead of deduplicating them"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/player/ApixUnifiedPlayback.kt",
  `    private fun qualityLabel(link: ExtractorLink): String = when {
        link.quality >= 2160 -> "4K"
        link.quality > 0 && link.quality != 400 -> "\${link.quality}p"
        else -> stripQuality(link.name).ifBlank { "Auto" }
    }`,
  `    private fun qualityLabel(link: ExtractorLink): String {
        val base = when {
            link.quality >= 2160 -> "4K"
            link.quality > 0 && link.quality != 400 -> "\${link.quality}p"
            else -> stripQuality(link.name).ifBlank { "Auto" }
        }
        val detail = stripQuality(link.name).takeIf {
            it.isNotBlank() && !it.equals(link.source, ignoreCase = true)
        }
        return if (detail != null && !base.equals(detail, ignoreCase = true)) "$base • $detail" else base
    }`,
  "Show distinct stream and audio labels below each extension server"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/player/ApixUnifiedPlayback.kt",
  "        val audioSources: List<AudioSource> = emptyList(),",
  "        var audioSources: List<AudioSource> = emptyList(),",
  "Allow audio tracks from all qualities of one extension to be merged"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/player/ApixUnifiedPlayback.kt",
  `                }
                // never let the same quality show twice inside one server
                val label = qualityLabel(link)`,
  `                }
                if (link.audioSources.isNotEmpty()) {
                    server.audioSources = (server.audioSources + link.audioSources.map {
                        AudioSource(name = it.name, url = it.url)
                    }).distinctBy { it.url.orEmpty().lowercase(Locale.ROOT) }
                }
                // never let the same quality show twice inside one server
                val label = qualityLabel(link)`,
  "Merge per-stream audio tracks without splitting the extension server"
);


replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/ApixLauncherActivity.kt",
  `    fun toggleNotifications(item: ApixItem, enabled: Boolean) {`,
  `    val vegaNotificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        context.getSharedPreferences("vega_download_permission", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("prompted", true).apply()
        if (!granted) {
            Toast.makeText(context, "تم رفض إشعارات التحميل؛ سيستمر تنزيل المصادر ويمكن فحصها من صفحة التشخيص", Toast.LENGTH_LONG).show()
        }
        com.apix.app.ui.Home.Movies.engine.VegaProviderSyncWorker.schedule(context)
    }
    LaunchedEffect(Unit) {
        val permissionGranted = Build.VERSION.SDK_INT < 33 ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val alreadyPrompted = context.getSharedPreferences("vega_download_permission", android.content.Context.MODE_PRIVATE)
            .getBoolean("prompted", false)
        if (permissionGranted) {
            com.apix.app.ui.Home.Movies.engine.VegaProviderSyncWorker.schedule(context)
        } else if (!alreadyPrompted) {
            vegaNotificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // Permission was declined previously: keep installation functional but silent.
            com.apix.app.ui.Home.Movies.engine.VegaProviderSyncWorker.schedule(context)
        }
    }

    fun toggleNotifications(item: ApixItem, enabled: Boolean) {`,
  "Request Android notification permission before starting the repository download"
);

// Replace the settings-schema screen with an actual installed-source inventory.
const diagnosticsScreenSource = `package com.apix.app.ui.Home.Movies.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.apix.app.ui.Home.Movies.engine.VegaProviderEngine
import com.apix.app.ui.Home.Movies.data.VegaExtensionDownloadNotification
import com.apix.app.ui.Home.Movies.engine.VegaProviderRepository
import com.apix.app.ui.Home.Movies.ui.components.AppTopBar
import com.apix.app.ui.Home.Movies.ui.theme.ApixBackground
import com.apix.app.ui.Home.Movies.ui.theme.ApixGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

@Composable
fun VegaProviderSettingsScreen(context: Context, onBack: () -> Unit) {
    val engine = remember(context) { VegaProviderEngine(context) }
    val scope = rememberCoroutineScope()
    var reports by remember { mutableStateOf<List<VegaProviderEngine.RepositoryInstallResult>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var forceRefresh by remember { mutableStateOf(false) }

    fun load(force: Boolean) {
        scope.launch {
            loading = true
            forceRefresh = force
            VegaExtensionDownloadNotification.downloading(context.applicationContext)
            try {
                reports = withContext(Dispatchers.IO) { engine.prepareAll(forceRefresh = force) }
                if (reports.isNotEmpty() && reports.all { it.snapshot != null }) {
                    VegaExtensionDownloadNotification.completed(context.applicationContext)
                } else {
                    VegaExtensionDownloadNotification.failed(context.applicationContext)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                reports = emptyList()
                VegaExtensionDownloadNotification.failed(context.applicationContext)
                android.util.Log.w("VegaDiagnostics", "Repository inspection failed", error)
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(engine) { load(false) }

    val snapshots = reports.mapNotNull { it.snapshot }
    val providers = snapshots.flatMap { it.providers }
    val enabledCount = providers.count { !it.disabled }
    val completeCount = providers.count {
        !it.disabled && it.role == VegaProviderRepository.ProviderRole.FULL_PROVIDER
    }

    Column(Modifier.fillMaxSize().background(ApixBackground)) {
        AppTopBar("تشخيص مصادر Vega", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "هذه القائمة تُقرأ من manifest.json وملفات dist المثبتة فعلياً على الجهاز، وليست أسماء ثابتة أو إعدادات يدوية.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { load(false) }, enabled = !loading) { Text("تحديث الحالة") }
                    Button(onClick = { load(true) }, enabled = !loading) { Text("إعادة تنزيل الإضافات") }
                }
                if (loading) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = ApixGold)
                        Text(
                            if (forceRefresh) "جارٍ تنزيل المستودعات وفحصها…" else "جارٍ فحص الملفات المثبتة…",
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InventoryCount("المستودعات", reports.size, Modifier.weight(1f))
                    InventoryCount("الإضافات", providers.size, Modifier.weight(1f))
                    InventoryCount("المفعّلة", enabledCount, Modifier.weight(1f))
                    InventoryCount("المكتملة", completeCount, Modifier.weight(1f))
                }
            }
            if (!loading && reports.isEmpty()) {
                item { Text("لم يصل أي رابط مستودع من محرك المصادر 3.", color = MaterialTheme.colorScheme.error) }
            }
            items(reports, key = { it.repositoryUrl }) { report ->
                val snapshot = report.snapshot
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(report.repositoryUrl, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
                        if (snapshot == null) {
                            Text("فشل تنزيل هذا المستودع أو تثبيته", color = MaterialTheme.colorScheme.error)
                            Text(report.error ?: "لم يرجع المحرك تفاصيل الخطأ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Text(
                                "تم التثبيت • \${snapshot.providers.size} إضافة • \${snapshot.providers.count { !it.disabled }} مفعّلة",
                                color = ApixGold,
                            )
                            Text("آخر تثبيت: \${Date(snapshot.installedAt)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            Text("ملفات الإضافات الفعلية:", color = MaterialTheme.colorScheme.onSurface)
                            snapshot.providers.forEach { provider ->
                                val role = when (provider.role) {
                                    VegaProviderRepository.ProviderRole.FULL_PROVIDER -> "مصدر مكتمل"
                                    VegaProviderRepository.ProviderRole.STREAM_HELPER -> "مساعد بث"
                                    VegaProviderRepository.ProviderRole.PARTIAL -> "ملفات ناقصة"
                                }
                                Column(
                                    Modifier.fillMaxWidth().padding(top = 6.dp, start = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(provider.displayName, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            if (provider.disabled) "معطّلة" else role,
                                            color = if (provider.disabled) MaterialTheme.colorScheme.onSurfaceVariant else ApixGold,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Text(
                                        "\${provider.value} • v\${provider.version}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        "الملفات: \${provider.modules.sorted().joinToString(", ").ifBlank { "لا توجد ملفات صالحة" }}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InventoryCount(label: String, value: Int, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), color = ApixGold, style = MaterialTheme.typography.titleLarge)
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
`;
writeFileSync(
  join(root, "android/app/src/main/java/com/apix/app/ui/Home/Movies/ui/settings/VegaProviderSettingsScreen.kt"),
  diagnosticsScreenSource,
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixViewModel.kt",
  `                    workerStatus = if (catalog.workerUrl.isNotBlank()) "متصل بالوركر" else "تحميل محلي",
                    language = repo.getLanguage(),`,
  `                    workerStatus = if (catalog.workerUrl.isNotBlank()) "متصل بالوركر" else "تحميل محلي",
                    showVegaSettings = repo.shouldShowVegaSettings(),
                    language = repo.getLanguage(),`,
  "Read Engine 3 visibility switch from the current movie config"
);

replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixViewModel.kt",
  `            }.onSuccess { catalog ->
                state.value = state.value.copy(`,
  `            }.onSuccess { catalog ->
                val showVegaSettings = withContext(Dispatchers.IO) { repo.shouldShowVegaSettings() }
                state.value = state.value.copy(`,
  "Fetch Engine 3 visibility configuration off the Android main thread"
);
replaceExactly(
  "android/app/src/main/java/com/apix/app/ui/Home/Movies/data/ApixViewModel.kt",
  "showVegaSettings = repo.shouldShowVegaSettings(),",
  "showVegaSettings = showVegaSettings,",
  "Use the already-fetched Engine 3 visibility value in Compose state"
);



// The source diagnostics entry exists only when Engine 3 explicitly enables it.
{
  const settingsPath = join(root, "android/app/src/main/java/com/apix/app/ui/Home/Movies/ui/settings/SettingsScreen.kt");
  let settingsSource = readFileSync(settingsPath, "utf8");
  if (!settingsSource.includes("if (state.showVegaSettings)")) {
    const rowMarker = 'SettingsRow("مصادر المشاهدة (Vega)"';
    const start = settingsSource.indexOf(rowMarker);
    if (start < 0) throw new Error("Vega diagnostics settings row could not be found in generated SettingsScreen.");
    const lineStart = settingsSource.lastIndexOf("\n", start) + 1;
    const indent = settingsSource.slice(lineStart, start).match(/^\s*/)?.[0] ?? "";
    const opening = settingsSource.indexOf("{", start);
    if (opening < 0) throw new Error("Vega diagnostics settings row has no opening block.");
    let depth = 0;
    let inString = false;
    let escaped = false;
    let end = -1;
    for (let i = opening; i < settingsSource.length; i++) {
      const ch = settingsSource[i];
      if (inString) {
        if (escaped) escaped = false;
        else if (ch === "\\") escaped = true;
        else if (ch === '"') inString = false;
        continue;
      }
      if (ch === '"') { inString = true; continue; }
      if (ch === "{") depth++;
      else if (ch === "}") {
        depth--;
        if (depth === 0) { end = i + 1; break; }
      }
    }
    if (end < 0) throw new Error("Vega diagnostics settings row block is not balanced.");
    const row = settingsSource.slice(lineStart, end).trimEnd();
    const indented = row.split("\n").map(line => indent + "    " + line.trimStart()).join("\n");
    settingsSource =
      settingsSource.slice(0, lineStart) +
      indent + "if (state.showVegaSettings) {\n" +
      indented + "\n" +
      indent + "}\n" +
      settingsSource.slice(end);
    writeFileSync(settingsPath, settingsSource);
  }
}

// The skip-marker block needs resolvedConfig before its first use. The original
// declaration remains later in PlayerScreen, so keep only the first declaration.
{
  const playerPath = join(root, "android/app/src/main/java/com/apix/app/ui/screens/PlayerScreen.kt");
  let playerSource = readFileSync(playerPath, "utf8");

  const declarationLine = "    var resolvedConfig by remember { mutableStateOf(config) }";
  const sourceLines = playerSource.split(/\r?\n/);
  const normalizedLines = [];
  let keptFirst = false;
  let removedDuplicates = 0;
  for (const line of sourceLines) {
    if (line === declarationLine) {
      if (keptFirst) {
        removedDuplicates += 1;
        continue;
      }
      keptFirst = true;
    }
    normalizedLines.push(line);
  }
  if (!keptFirst) {
    throw new Error("PlayerScreen resolvedConfig declaration missing after Vega integration.");
  }
  if (removedDuplicates > 0) {
    playerSource = normalizedLines.join("\n");
    writeFileSync(playerPath, playerSource);
    console.log("Removed " + removedDuplicates + " duplicate resolvedConfig declarations; kept the early declaration.");
  } else {
    console.log("PlayerScreen resolvedConfig declaration count is valid.");
  }
}

writeFileSync(marker, new Date().toISOString() + "\n");
console.log("Applied APiX Vega integration overlay (" + patch.length + " bytes, " + parts.length + " parts).");
