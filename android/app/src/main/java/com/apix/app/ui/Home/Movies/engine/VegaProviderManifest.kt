package com.apix.app.ui.Home.Movies.engine

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.reflect.TypeToken

/**
 * Describes the upstream Vega provider contract without converting providers into APiX JSON rules.
 *
 * Vega's manifest.json is an array (not APiX's apix-sources.json object). Each enabled entry maps
 * to a provider directory whose executable modules are independently published under dist/{value}/.
 * A descriptor is discovery metadata only; it is never reported as runnable until a compatible
 * JavaScript runtime and all required Vega context capabilities are available.
 */
data class VegaProviderDescriptor(
    val id: String,
    val displayName: String,
    val version: String,
    val icon: String?,
    val region: String,
    val hasSettings: Boolean,
    val requiredModules: Set<String>,
    val optionalModules: Set<String>,
) {
    fun moduleUrl(repositoryBaseUrl: String, module: String): String {
        require(module in requiredModules || module in optionalModules) { "Vega module is not present in the manifest: $module" }
        val base = repositoryBaseUrl.trimEnd('/')
        return "$base/dist/$id/$module.js"
    }
}

data class VegaManifestEntry(
    val display_name: String = "",
    val value: String = "",
    val version: String = "",
    val icon: String? = null,
    val type: String = "global",
    val disabled: Boolean = false,
    val hasSettings: Boolean = false,
)

object VegaProviderManifest {
    private val gson = Gson()
    private val entryType = object : TypeToken<List<VegaManifestEntry>>() {}.type
    private val validId = Regex("^[A-Za-z0-9_-]{1,80}$")
    private val CORE_MODULES = setOf("catalog", "posts", "meta", "stream")
    private val OPTIONAL_MODULES = setOf("episodes", "settings")

    /**
     * Parse the real Vega manifest format and construct module locations from the repository's
     * published dist layout. Disabled entries are excluded unless explicitly requested.
     */
    fun parse(
        manifestJson: String,
        repositoryBaseUrl: String,
        availableModuleIds: Set<String>? = null,
        includeDisabled: Boolean = false,
    ): List<VegaProviderDescriptor> {
        require(repositoryBaseUrl.startsWith("https://")) { "Vega repository must use HTTPS" }
        val entries = try {
            gson.fromJson<List<VegaManifestEntry>>(manifestJson, entryType)
                ?: throw JsonParseException("Vega manifest is empty")
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid Vega manifest.json: ${error.message}", error)
        }

        require(entries.size <= MAX_MANIFEST_ENTRIES) { "Vega manifest exceeds the supported entry limit" }
        return entries.asSequence()
            .filter { includeDisabled || !it.disabled }
            .filter { it.value.matches(validId) && it.display_name.isNotBlank() && it.version.isNotBlank() }
            .filter { it.type.isNotBlank() }
            .filter { availableModuleIds == null || it.value in availableModuleIds }
            .map { entry ->
                // Vega providers are module-based. catalog/posts/meta/stream form the core contract;
                // episodes and settings are optional modules.
                VegaProviderDescriptor(
                    id = entry.value,
                    displayName = entry.display_name,
                    version = entry.version,
                    icon = entry.icon?.takeIf { it.startsWith("https://") },
                    region = entry.type,
                    hasSettings = entry.hasSettings,
                    requiredModules = CORE_MODULES,
                    optionalModules = OPTIONAL_MODULES,
                )
            }
            .distinctBy { it.id }
            .toList()
    }

    const val MAX_MANIFEST_ENTRIES = 200
}
