package com.apix.theme.core

import java.io.File

data class InstalledTheme(
    val themeId: String, val name: String, val version: String, val author: String, val description: String,
    val trust: ThemeTrust, val installedAt: Long, val screens: List<String>, val previews: List<String>,
)

sealed interface ThemeImportResult {
    data class Installed(val theme: InstalledTheme, val warnings: List<ValidationIssue>) : ThemeImportResult
    data class Rejected(val code: String, val issues: List<ValidationIssue>) : ThemeImportResult
}

/**
 * File-backed theme catalog shared by Android and Windows (iOS mirrors the same layout in Swift):
 *   <root>/themes/<themeId>/…   validated, extracted packages
 *   <root>/staging/<uuid>/      in-progress imports (deleted on success or failure)
 *   <root>/state.json           {"active": id|null, "previous": id|null}
 * Activation is atomic (write temp + rename). Classic UI == active null.
 */
class ThemeRepository(
    private val root: File,
    private val platform: ThemePlatform,
    private val capabilities: () -> Set<String>,
    private val trustStore: ThemeIntegrity.TrustStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val themesDir = File(root, "themes")
    private val stagingDir = File(root, "staging")
    private val stateFile = File(root, "state.json")
    private val cache = HashMap<String, ThemePackage>()
    /** Why the last [load] returned null (for the app's failure report). */
    @Volatile var lastLoadError: String? = null
        private set

    init { themesDir.mkdirs(); stagingDir.listFiles()?.forEach { it.deleteRecursively() } }

    @Synchronized fun importZip(zip: File): ThemeImportResult {
        val stage = File(stagingDir, java.util.UUID.randomUUID().toString())
        try {
            val hashes = ThemeZip.extract(zip, stage)
            val trust = ThemeIntegrity.verify(stage, hashes, trustStore)
            val parser = ThemePackageParser(platform, capabilities())
            val pkg = parser.parse(stage, trust)
            val info = infoOf(pkg, clock())
            File(stage, ".installed.json").writeText(ThemeJson.write(mapOf("trust" to trust.name, "installedAt" to info.installedAt)))
            val target = File(themesDir, pkg.manifest.themeId)
            val old = File(stagingDir, "old-" + java.util.UUID.randomUUID())
            if (target.exists() && !target.renameTo(old)) return ThemeImportResult.Rejected("STORE", listOf(ValidationIssue("STORE", "themes", "Could not replace installed theme")))
            if (!stage.renameTo(target)) {
                old.renameTo(target)
                return ThemeImportResult.Rejected("STORE", listOf(ValidationIssue("STORE", "themes", "Could not install theme")))
            }
            old.deleteRecursively()
            cache.remove(pkg.manifest.themeId)
            return ThemeImportResult.Installed(info, parser.warnings())
        } catch (e: ThemeZip.RejectedException) {
            return ThemeImportResult.Rejected(e.code, listOf(ValidationIssue(e.code, "package", e.message ?: e.code)))
        } catch (e: ThemeValidationException) {
            return ThemeImportResult.Rejected("VALIDATION", e.issues)
        } catch (e: Exception) {
            return ThemeImportResult.Rejected("IMPORT_FAILED", listOf(ValidationIssue("IMPORT_FAILED", "package", e.message ?: e.javaClass.simpleName)))
        } finally {
            if (stage.exists()) stage.deleteRecursively()
        }
    }

    private fun infoOf(pkg: ThemePackage, installedAt: Long) = InstalledTheme(
        pkg.manifest.themeId, pkg.manifest.name, pkg.manifest.version, pkg.manifest.author, pkg.manifest.description,
        pkg.trust, installedAt, pkg.screens.keys.toList(),
        (pkg.manifest.raw["previews"].asList().orEmpty().filterIsInstance<String>()).filter { File(pkg.rootDir, it).isFile },
    )

    /** Re-verifies checksums and re-validates on every load, so on-disk tampering is detected. */
    @Synchronized fun load(themeId: String): ThemePackage? {
        cache[themeId]?.let { return it }
        val dir = File(themesDir, themeId)
        if (!dir.isDirectory || !ThemePackageParser.THEME_ID.matches(themeId)) return null
        return try {
            val hashes = ThemeIntegrity.hashDir(dir).filterKeys { it != ".installed.json" }
            val trust = ThemeIntegrity.verify(dir, hashes, trustStore.copy(allowUntrusted = true))
            ThemePackageParser(platform, capabilities()).parse(dir, trust).also { cache[themeId] = it; lastLoadError = null }
        } catch (e: ThemeValidationException) {
            lastLoadError = "$themeId: " + e.issues.take(30).joinToString("\n") { "[${it.code}] ${it.path}: ${it.message}" }; null
        } catch (e: Exception) { lastLoadError = "$themeId: $e"; null }
    }

    @Synchronized fun installed(): List<InstalledTheme> = themesDir.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { d ->
        val pkg = load(d.name) ?: return@mapNotNull null
        val meta = runCatching { ThemeJson.parseObject(File(d, ".installed.json").readText()) }.getOrNull()
        infoOf(pkg, meta?.get("installedAt").asNum()?.toLong() ?: d.lastModified())
    }.sortedByDescending { it.installedAt }

    private fun readState(): Map<String, Any?> = runCatching { ThemeJson.parseObject(stateFile.readText()) }.getOrNull() ?: emptyMap()

    private fun writeState(active: String?, previous: String?) {
        val tmp = File(root, "state.json.tmp")
        tmp.writeText(ThemeJson.write(mapOf("active" to active, "previous" to previous, "updatedAt" to clock())))
        if (!tmp.renameTo(stateFile)) { stateFile.delete(); if (!tmp.renameTo(stateFile)) throw IllegalStateException("Cannot persist theme state") }
    }

    @Synchronized fun activeId(): String? = readState()["active"].asStr()
    @Synchronized fun previousId(): String? = readState()["previous"].asStr()

    /** Loads the active theme; a theme that no longer validates falls back to Classic. */
    @Synchronized fun activePackage(): ThemePackage? {
        val id = activeId() ?: return null
        return load(id) ?: run { writeState(null, id); null }
    }

    /** Validates and initializes first; the state file changes only after that succeeded. */
    @Synchronized fun activate(themeId: String): Result<ThemePackage> {
        cache.remove(themeId)
        val pkg = load(themeId) ?: return Result.failure(IllegalStateException("Theme is missing or no longer valid"))
        writeDisabled(themeId, emptySet())
        writeState(themeId, activeId())
        return Result.success(pkg)
    }

    @Synchronized fun restoreClassic() = writeState(null, activeId())

    /** Called when the renderer fails with the active theme: go back to the previous good state. */
    @Synchronized fun rollback(failedId: String) {
        if (activeId() != failedId) return
        val prev = previousId()?.takeIf { it != failedId && load(it) != null }
        writeState(prev, null)
    }

    @Synchronized fun remove(themeId: String): Boolean {
        if (!ThemePackageParser.THEME_ID.matches(themeId)) return false
        if (activeId() == themeId) writeState(null, null)
        cache.remove(themeId)
        return File(themesDir, themeId).deleteRecursively()
    }

    // ── Crash recovery, per screen ──
    // Every themed screen is marked "pending" while its first frame is being drawn. If the
    // process dies before the mark is cleared, the next start disables only those screens of
    // that theme (the classic screen is used there); the rest of the theme keeps working. The
    // theme is rolled back to the previous state only when none of its screens is left.
    private val pendingFile = File(root, "render.pending")
    private val disabledFile = File(root, "disabled-screens.json")

    private fun pendingLines(): MutableSet<String> =
        runCatching { pendingFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet() }.getOrNull() ?: mutableSetOf()
    private fun writePending(lines: Set<String>) {
        runCatching { if (lines.isEmpty()) pendingFile.delete() else pendingFile.writeText(lines.joinToString("\n")) }
    }

    @Synchronized fun beginRender(themeId: String, screenId: String = "*") {
        writePending(pendingLines().apply { add("$themeId\t$screenId") })
    }
    @Synchronized fun confirmRender(themeId: String, screenId: String = "*") {
        val l = pendingLines(); if (l.remove("$themeId\t$screenId") || l.remove(themeId)) writePending(l)
    }

    /** Screens of [themeId] that crashed while drawing; the app shows its classic screen there. */
    @Synchronized fun disabledScreens(themeId: String): Set<String> =
        runCatching { ThemeJson.parseObject(disabledFile.readText())[themeId].asList()?.mapNotNull { it as? String }?.toSet() }.getOrNull() ?: emptySet()

    private fun writeDisabled(themeId: String, screens: Set<String>) {
        val all = runCatching { ThemeJson.parseObject(disabledFile.readText()) }.getOrNull()?.let { LinkedHashMap(it) } ?: LinkedHashMap()
        if (screens.isEmpty()) all.remove(themeId) else all[themeId] = screens.sorted()
        runCatching { if (all.isEmpty()) disabledFile.delete() else disabledFile.writeText(ThemeJson.write(all)) }
    }

    /** A fresh activation (or re-import) gives every screen another chance. */
    @Synchronized fun clearDisabled(themeId: String) = writeDisabled(themeId, emptySet())

    /** Call once at startup, before rendering. Returns the theme id that was affected, if any. */
    @Synchronized fun recoverFromCrash(): String? {
        val lines = pendingLines().takeIf { it.isNotEmpty() } ?: return null
        writePending(emptySet())
        val active = activeId() ?: return null
        val crashed = lines.mapNotNull { l ->
            val (t, sc) = if ('\t' in l) l.substringBefore('\t') to l.substringAfter('\t') else l to "*"
            sc.takeIf { t == active }
        }
        if (crashed.isEmpty()) return null
        if ("*" in crashed) { rollback(active); return active }
        val disabled = disabledScreens(active) + crashed
        writeDisabled(active, disabled)
        val pkg = load(active)
        if (pkg == null || pkg.screens.keys.all { it in disabled }) { rollback(active); writeDisabled(active, emptySet()) }
        return active
    }

    fun assetFile(pkg: ThemePackage, src: String): File? {
        if (!src.startsWith("asset://")) return null
        val rel = src.removePrefix("asset://")
        if (pkg.manifest.assets.none { it.path == rel }) return null
        val f = File(pkg.rootDir, rel).canonicalFile
        return f.takeIf { it.path.startsWith(pkg.rootDir.canonicalPath + File.separator) && it.isFile }
    }
}
