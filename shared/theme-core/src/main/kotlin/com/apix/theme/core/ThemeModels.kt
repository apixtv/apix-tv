package com.apix.theme.core

/** Version of this runtime. A package's runtimeCompatibility.minRuntime must be <= this. */
const val THEME_RUNTIME_VERSION = "1.0.0"
const val THEME_SCHEMA_VERSION = 1

enum class ThemePlatform(val id: String) {
    ANDROID("android"), IOS("ios"), IPADOS("ipados"), TVOS("tvos"), MAC_CATALYST("macCatalyst"), WINDOWS("windows");
    companion object { fun of(id: String): ThemePlatform? = entries.firstOrNull { it.id == id } }
}

data class ThemeScreenRef(val id: String, val file: String)
data class ThemeAssetRef(val path: String, val type: String, val bytes: Long, val width: Int?, val height: Int?)

data class ThemeManifest(
    val schemaVersion: Int,
    val themeId: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val minRuntime: String,
    val targetPlatforms: List<String>,
    val screens: List<ThemeScreenRef>,
    val requiredComponents: List<String>,
    val requiredActions: List<String>,
    val hardCapabilities: List<String>,
    val softCapabilities: List<String>,
    val assets: List<ThemeAssetRef>,
    val platformOverrides: Map<String, Any?>,
    /** "classic": a screen the theme lacks shows the Classic UI. "reject": the theme is incompatible. */
    val missingScreenPolicy: String,
    val checksumsFile: String,
    val signatureFile: String?,
    val publisherKeyId: String?,
    val raw: Map<String, Any?>,
) {
    fun targets(p: ThemePlatform) = "all" in targetPlatforms || p.id in targetPlatforms
}

/** Action reference inside a node: {"action":"player.seekBy","args":{"ms":-10000}} */
data class ThemeActionRef(val action: String, val args: Map<String, Any?>)

data class ThemeRepeat(val items: String, val alias: String, val key: String?, val limit: Int?)

data class ThemeVariantProps(val condition: Map<String, Any?>, val props: Map<String, Any?>)

data class ThemeNode(
    val id: String,
    val type: String,
    val props: Map<String, Any?>,
    val repeat: ThemeRepeat?,
    val condition: Map<String, Any?>?,
    val on: Map<String, ThemeActionRef>,
    val children: List<ThemeNode>,
    val variants: List<ThemeVariantProps>,
    val a11yLabel: String?,
    /** Position inside the source document; used in validation messages. */
    val path: String,
)

/** A screen file may carry several layout trees; the first variant whose condition matches wins. */
data class ThemeScreen(val id: String, val variants: List<Pair<Map<String, Any?>, ThemeNode>>, val root: ThemeNode)

data class ThemePackage(
    val manifest: ThemeManifest,
    val tokens: Map<String, Any?>,
    val screens: Map<String, ThemeScreen>,
    /** Absolute directory holding the extracted package (assets resolve inside it only). */
    val rootDir: java.io.File,
    val trust: ThemeTrust,
)

enum class ThemeTrust { TRUSTED_PUBLISHER, UNTRUSTED_LOCAL }

data class ValidationIssue(val code: String, val path: String, val message: String, val blocking: Boolean = true) {
    override fun toString() = "[$code] $path: $message"
}

class ThemeValidationException(val issues: List<ValidationIssue>) :
    Exception(issues.filter { it.blocking }.take(8).joinToString("\n"))

/** Runtime environment the renderer evaluates conditions and variants against. */
data class ThemeEnvironment(
    val platform: ThemePlatform,
    val formFactor: String,          // phone | tablet | tv | desktop
    val widthDp: Int,
    val heightDp: Int,
    val rtl: Boolean,
    val reducedMotion: Boolean,
    val lowPerformance: Boolean,
    val capabilities: Set<String>,
) {
    val orientation get() = if (widthDp > heightDp) "landscape" else "portrait"
}

object SemVer {
    fun compare(a: String, b: String): Int {
        val pa = a.split('.', '-').take(3).map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.', '-').take(3).map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) { val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 }); if (d != 0) return d }
        return 0
    }
    val pattern = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$")
}
