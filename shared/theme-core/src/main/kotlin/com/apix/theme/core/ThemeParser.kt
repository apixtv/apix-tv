package com.apix.theme.core

import java.io.File

/**
 * Turns an extracted package directory into a typed, fully validated [ThemePackage].
 * Every unknown key, component, property, event, action, binding root or asset reference is a
 * blocking issue: nothing a renderer does not understand is ever loaded.
 */
class ThemePackageParser(
    private val platform: ThemePlatform,
    private val capabilities: Set<String>,
) {
    private val issues = mutableListOf<ValidationIssue>()
    private fun err(code: String, path: String, msg: String) { issues += ValidationIssue(code, path, msg) }
    private fun warn(code: String, path: String, msg: String) { issues += ValidationIssue(code, path, msg, blocking = false) }

    companion object {
        val THEME_ID = Regex("^[a-z][a-z0-9]*(\\.[a-z0-9][a-z0-9-]*){1,6}$")
        val NODE_ID = Regex("^[A-Za-z][A-Za-z0-9_-]{0,63}$")
        val SCREEN_FILE = Regex("^screens/[a-z0-9][a-z0-9.-]{0,60}\\.json$")
        val ASSET_PATH = Regex("^assets/(images|icons|fonts)/[A-Za-z0-9][A-Za-z0-9._-]{0,80}\\.(png|jpg|jpeg|webp|ttf|otf)$")
        val CAPABILITY = Regex("^[a-z][a-zA-Z0-9]*(\\.[a-zA-Z0-9]+){1,4}$")
        val COLOR = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
        private val MANIFEST_KEYS = setOf("schemaVersion", "themeId", "name", "version", "author", "description", "runtimeCompatibility",
            "targetPlatforms", "screens", "tokens", "assets", "requiredComponents", "requiredActions", "capabilityRequirements",
            "platformOverrides", "fallbackBehavior", "integrity", "previews")
        private val NODE_KEYS = setOf("id", "type", "props", "repeat", "when", "on", "children", "variants", "a11y")
        const val MAX_DEPTH = 40
        const val MAX_NODES_PER_SCREEN = 3000
        const val MAX_NODES_TOTAL = 10_000
    }

    private var totalNodes = 0
    private lateinit var assetPaths: Set<String>
    private var tokens: Map<String, Any?> = emptyMap()

    fun parse(dir: File, trust: ThemeTrust): ThemePackage {
        issues.clear(); skippedScreens.clear(); totalNodes = 0
        val manifestRaw = readJson(dir, "manifest.json") ?: throw ThemeValidationException(issues.toList())
        val manifest = parseManifest(manifestRaw)
        tokens = (readJson(dir, "tokens.json") ?: emptyMap()).let { mergeOverrides(it, manifest) }
        checkTokens(tokens, "tokens", 0)
        val screens = LinkedHashMap<String, ThemeScreen>()
        // Partial themes: with missingScreen = "classic" a screen that fails validation is
        // left out (the app draws its classic screen there) instead of rejecting the whole
        // theme. Only issues raised while reading that one screen file are isolated; manifest,
        // tokens, assets, integrity and ZIP safety stay fatal.
        val lenient = manifest.missingScreenPolicy == "classic"
        val isolated = mutableListOf<ValidationIssue>()
        for (ref in manifest.screens) {
            val mark = issues.size
            val parsed = readJson(dir, ref.file)?.let { parseScreen(ref, it) }
            val local = issues.subList(mark, issues.size).toList()
            if (lenient && local.any { it.blocking }) {
                repeat(issues.size - mark) { issues.removeAt(issues.size - 1) }
                isolated += local
                local.forEach { issues += it.copy(blocking = false) }
                warn("SCREEN_SKIPPED", ref.file, "Screen '${ref.id}' failed validation and was skipped; the classic screen is used there")
                skippedScreens += ref.id
            } else if (parsed != null) screens[ref.id] = parsed
        }
        if (lenient && screens.isEmpty() && isolated.isNotEmpty()) {
            // Nothing usable is left: report the real reasons as blocking.
            issues += isolated
            err("NO_USABLE_SCREENS", "manifest.screens", "Every screen failed validation")
        }
        for (a in manifest.assets) {
            val f = File(dir, a.path)
            if (!f.isFile) err("ASSET_MISSING", "manifest.assets", "Asset not in package: ${a.path}")
            else if (f.length() != a.bytes) err("ASSET_SIZE", "manifest.assets", "Declared size differs for ${a.path}")
        }
        if (issues.any { it.blocking }) throw ThemeValidationException(issues.toList())
        return ThemePackage(manifest, tokens, screens, dir, trust)
    }

    fun warnings(): List<ValidationIssue> = issues.filter { !it.blocking }

    /** Screen ids left out of the last parsed package (failed validation or unknown to this runtime). */
    val skippedScreens = mutableListOf<String>()

    private fun readJson(dir: File, rel: String): Map<String, Any?>? {
        val f = File(dir, rel)
        if (!f.isFile) { err("FILE_MISSING", rel, "Required file is missing"); return null }
        return try { ThemeJson.parseObject(f.readText(Charsets.UTF_8)) } catch (e: Exception) {
            err("JSON_INVALID", rel, e.message ?: "Malformed JSON"); null
        }
    }

    private fun strictKeys(m: Map<String, Any?>, allowed: Set<String>, path: String) {
        m.keys.filter { it !in allowed }.forEach { err("UNKNOWN_FIELD", "$path.$it", "Unknown field") }
    }

    private fun strList(v: Any?, path: String): List<String> {
        if (v == null) return emptyList()
        val l = v.asList() ?: run { err("TYPE", path, "Expected a list of strings"); return emptyList() }
        return l.mapNotNull { it as? String ?: run { err("TYPE", path, "Expected strings"); null } }
    }

    private fun parseManifest(m: Map<String, Any?>): ThemeManifest {
        strictKeys(m, MANIFEST_KEYS, "manifest")
        val schema = m["schemaVersion"].asNum()?.toInt() ?: -1
        if (schema != THEME_SCHEMA_VERSION) err("SCHEMA_VERSION", "manifest.schemaVersion", "Unsupported schema version $schema (runtime supports $THEME_SCHEMA_VERSION)")
        val themeId = m["themeId"].asStr().orEmpty()
        if (!THEME_ID.matches(themeId)) err("THEME_ID", "manifest.themeId", "themeId must look like com.publisher.theme")
        val name = m["name"].asStr().orEmpty()
        if (name.isBlank() || name.length > 60) err("NAME", "manifest.name", "Name must be 1–60 characters")
        val version = m["version"].asStr().orEmpty()
        if (!SemVer.pattern.matches(version)) err("VERSION", "manifest.version", "version must be MAJOR.MINOR.PATCH")
        val compat = m["runtimeCompatibility"].asMap().orEmpty()
        strictKeys(compat, setOf("minRuntime"), "manifest.runtimeCompatibility")
        val minRuntime = compat["minRuntime"].asStr() ?: "1.0.0"
        if (!SemVer.pattern.matches(minRuntime)) err("RUNTIME", "manifest.runtimeCompatibility.minRuntime", "Invalid version")
        else if (SemVer.compare(minRuntime, THEME_RUNTIME_VERSION) > 0) err("RUNTIME_TOO_OLD", "manifest.runtimeCompatibility", "Theme needs runtime $minRuntime, this app has $THEME_RUNTIME_VERSION")
        val targets = strList(m["targetPlatforms"], "manifest.targetPlatforms")
        targets.filter { it != "all" && ThemePlatform.of(it) == null }.forEach { err("PLATFORM", "manifest.targetPlatforms", "Unknown platform '$it'") }
        if (targets.isEmpty()) err("PLATFORM", "manifest.targetPlatforms", "No target platforms")
        else if ("all" !in targets && platform.id !in targets) err("PLATFORM_NOT_TARGETED", "manifest.targetPlatforms", "Theme does not target ${platform.id}")

        val lenientScreens = (m["fallbackBehavior"].asMap()?.get("missingScreen").asStr() ?: "classic") == "classic"
        val screens = mutableListOf<ThemeScreenRef>()
        val screensRaw = m["screens"].asList() ?: run { err("SCREENS", "manifest.screens", "screens list required"); emptyList() }
        screensRaw.forEachIndexed { i, s ->
            val sm = s.asMap() ?: run { err("TYPE", "manifest.screens[$i]", "Expected object"); return@forEachIndexed }
            strictKeys(sm, setOf("id", "file"), "manifest.screens[$i]")
            val id = sm["id"].asStr().orEmpty(); val file = sm["file"].asStr().orEmpty()
            if (!SCREEN_FILE.matches(file)) err("SCREEN_FILE", "manifest.screens[$i].file", "Screen files must be screens/<name>.json")
            if (screens.any { it.id == id || it.file == file }) err("DUPLICATE_SCREEN", "manifest.screens[$i]", "Duplicate screen")
            if (id !in ThemeScreens.ALL) {
                // A screen from a newer runtime: an older app keeps its classic screen there.
                if (lenientScreens && id.isNotBlank()) { warn("SCREEN_ID", "manifest.screens[$i].id", "Screen '$id' is not part of this runtime; skipped"); skippedScreens += id }
                else err("SCREEN_ID", "manifest.screens[$i].id", "Unknown screen id '$id'")
                return@forEachIndexed
            }
            screens += ThemeScreenRef(id, file)
        }
        if (screens.isEmpty()) err("NO_SCREENS", "manifest.screens", "Theme defines no screens")

        val reqComponents = strList(m["requiredComponents"], "manifest.requiredComponents")
        reqComponents.filter { it !in ThemeCatalogue.components }.forEach { err("MISSING_COMPONENT", "manifest.requiredComponents", "Component not supported by this runtime: $it") }
        val reqActions = strList(m["requiredActions"], "manifest.requiredActions")
        reqActions.filter { it !in ThemeActions.all }.forEach { err("UNKNOWN_ACTION", "manifest.requiredActions", "Unregistered action: $it") }
        val caps = m["capabilityRequirements"].asMap().orEmpty()
        strictKeys(caps, setOf("hard", "soft"), "manifest.capabilityRequirements")
        val hard = strList(caps["hard"], "manifest.capabilityRequirements.hard")
        val soft = strList(caps["soft"], "manifest.capabilityRequirements.soft")
        (hard + soft).filterNot { CAPABILITY.matches(it) }.forEach { err("CAPABILITY", "manifest.capabilityRequirements", "Invalid capability id '$it'") }
        hard.filter { it !in capabilities }.forEach { err("MISSING_CAPABILITY", "manifest.capabilityRequirements.hard", "Required capability unavailable on this device: $it") }
        soft.filter { it !in capabilities }.forEach { warn("SOFT_CAPABILITY", "manifest.capabilityRequirements.soft", "Optional capability unavailable, fallback used: $it") }

        val assets = mutableListOf<ThemeAssetRef>()
        m["assets"].asList().orEmpty().forEachIndexed { i, a ->
            val am = a.asMap() ?: run { err("TYPE", "manifest.assets[$i]", "Expected object"); return@forEachIndexed }
            strictKeys(am, setOf("path", "type", "bytes", "width", "height"), "manifest.assets[$i]")
            val path = am["path"].asStr().orEmpty()
            if (!ASSET_PATH.matches(path)) err("ASSET_PATH", "manifest.assets[$i].path", "Invalid asset path '$path'")
            val type = am["type"].asStr().orEmpty()
            if (type !in setOf("image", "icon", "font")) err("ASSET_TYPE", "manifest.assets[$i].type", "type must be image, icon or font")
            val bytes = am["bytes"].asNum()?.toLong() ?: -1
            if (bytes !in 1..(4L * 1024 * 1024)) err("ASSET_BYTES", "manifest.assets[$i].bytes", "Asset size must be 1 B – 4 MB")
            val w = am["width"].asNum()?.toInt(); val h = am["height"].asNum()?.toInt()
            if (type != "font" && (w == null || h == null || w !in 1..4096 || h !in 1..4096)) err("ASSET_DIMENSIONS", "manifest.assets[$i]", "Images need width/height within 1–4096")
            if (assets.any { it.path.lowercase() == path.lowercase() }) err("ASSET_DUPLICATE", "manifest.assets[$i]", "Duplicate asset path")
            assets += ThemeAssetRef(path, type, bytes, w, h)
        }
        if (assets.sumOf { it.bytes } > 24L * 1024 * 1024) err("ASSETS_TOTAL", "manifest.assets", "Total asset size exceeds 24 MB")
        assetPaths = assets.map { it.path }.toSet()

        val fallback = m["fallbackBehavior"].asMap().orEmpty()
        strictKeys(fallback, setOf("missingScreen"), "manifest.fallbackBehavior")
        val missingScreen = fallback["missingScreen"].asStr() ?: "classic"
        if (missingScreen !in setOf("classic", "reject")) err("FALLBACK", "manifest.fallbackBehavior.missingScreen", "Must be classic or reject")
        val integrity = m["integrity"].asMap() ?: run { err("INTEGRITY", "manifest.integrity", "integrity block required"); emptyMap() }
        strictKeys(integrity, setOf("checksums", "signature", "publisherKeyId", "algorithm"), "manifest.integrity")
        val checksums = integrity["checksums"].asStr() ?: "integrity/checksums.json"
        if (checksums != "integrity/checksums.json") err("INTEGRITY", "manifest.integrity.checksums", "Must be integrity/checksums.json")
        val sig = integrity["signature"].asStr()
        if (sig != null && sig != "integrity/signature.ed25519") err("INTEGRITY", "manifest.integrity.signature", "Must be integrity/signature.ed25519")
        val overrides = m["platformOverrides"].asMap().orEmpty()
        overrides.forEach { (k, v) ->
            if (ThemePlatform.of(k) == null) err("PLATFORM", "manifest.platformOverrides.$k", "Unknown platform")
            strictKeys(v.asMap() ?: emptyMap(), setOf("tokens"), "manifest.platformOverrides.$k")
        }
        m["previews"].asList()?.forEachIndexed { i, p ->
            val ps = p as? String
            if (ps == null || !Regex("^previews/[a-z0-9-]{1,40}\\.(png|jpg|webp)$").matches(ps)) err("PREVIEW", "manifest.previews[$i]", "Invalid preview path")
        }
        return ThemeManifest(schema, themeId, name, version, m["author"].asStr().orEmpty().take(80), m["description"].asStr().orEmpty().take(400),
            minRuntime, targets, screens, reqComponents, reqActions, hard, soft, assets, overrides, missingScreen, checksums, sig,
            integrity["publisherKeyId"].asStr(), m)
    }

    private fun mergeOverrides(base: Map<String, Any?>, manifest: ThemeManifest): Map<String, Any?> {
        val o = manifest.platformOverrides[platform.id].asMap()?.get("tokens").asMap() ?: return base
        fun merge(a: Map<String, Any?>, b: Map<String, Any?>): Map<String, Any?> {
            val r = LinkedHashMap(a)
            for ((k, v) in b) r[k] = if (a[k] is Map<*, *> && v is Map<*, *>) merge(a[k].asMap()!!, v.asMap()!!) else v
            return r
        }
        return merge(base, o)
    }

    private fun checkTokens(v: Any?, path: String, depth: Int) {
        if (depth > 6) { err("TOKENS_DEPTH", path, "Token nesting too deep"); return }
        when (v) {
            is Map<*, *> -> v.forEach { (k, x) -> checkTokens(x, "$path.$k", depth + 1) }
            is List<*> -> v.forEach { checkTokens(it, path, depth + 1) }
            is String -> { if (v.length > 300) err("TOKEN", path, "Token value too long"); if (ThemeBinding.hasTemplate(v)) err("TOKEN", path, "Tokens cannot bind data") }
            is Number, is Boolean, null -> {}
            else -> err("TOKEN", path, "Invalid token value")
        }
    }

    private fun parseScreen(ref: ThemeScreenRef, raw: Map<String, Any?>): ThemeScreen? {
        val p = ref.file
        strictKeys(raw, setOf("schemaVersion", "screen", "root", "variants"), p)
        if (raw["screen"] != ref.id) err("SCREEN_MISMATCH", "$p.screen", "File declares '${raw["screen"]}', manifest says '${ref.id}'")
        var count = 0
        fun node(v: Any?, path: String, depth: Int, aliases: Set<String>, ids: MutableSet<String>): ThemeNode? {
            val m = v.asMap() ?: run { err("TYPE", path, "Node must be an object"); return null }
            count++; totalNodes++
            if (depth > MAX_DEPTH) { err("MAX_DEPTH", path, "Layout tree deeper than $MAX_DEPTH"); return null }
            if (count > MAX_NODES_PER_SCREEN) { err("MAX_NODES", path, "Screen has more than $MAX_NODES_PER_SCREEN nodes"); return null }
            if (totalNodes > MAX_NODES_TOTAL) { err("MAX_NODES", path, "Theme has more than $MAX_NODES_TOTAL nodes"); return null }
            strictKeys(m, NODE_KEYS, path)
            val id = m["id"].asStr().orEmpty()
            if (!NODE_ID.matches(id)) err("NODE_ID", "$path.id", "Invalid node id '$id'")
            val type = m["type"].asStr().orEmpty()
            val spec = ThemeCatalogue.components[type]
            if (spec == null) { err("UNKNOWN_COMPONENT", "$path.type", "Unsupported component '$type'"); return null }
            val np = "$path<$id>"
            val repeat = m["repeat"].asMap()?.let { r ->
                strictKeys(r, setOf("items", "as", "key", "limit"), "$np.repeat")
                val items = r["items"].asStr().orEmpty(); val alias = r["as"].asStr() ?: "item"
                checkPath(items, ref.id, aliases, "$np.repeat.items")
                if (!Regex("^[a-z][a-zA-Z0-9]{0,20}$").matches(alias) || alias in ThemeDataKeys.ROOTS) err("REPEAT_ALIAS", "$np.repeat.as", "Invalid alias")
                val limit = r["limit"].asNum()?.toInt()
                if (limit != null && limit !in 1..500) err("REPEAT_LIMIT", "$np.repeat.limit", "limit must be 1–500")
                ThemeRepeat(items, alias, r["key"].asStr(), limit)
            }
            // Repeat instances share an id template, so uniqueness is checked per static tree.
            if (!ids.add(id)) err("DUPLICATE_NODE_ID", np, "Duplicate node id '$id'")
            val scope = if (repeat != null) aliases + repeat.alias else aliases
            val props = m["props"].asMap().orEmpty()
            checkProps(props, spec, ref.id, scope, "$np.props")
            val cond = m["when"]?.let { c -> ThemeConditions.check(c)?.let { err("CONDITION", "$np.when", it) }; checkConditionPaths(c, ref.id, scope, "$np.when"); c.asMap() }
            val on = LinkedHashMap<String, ThemeActionRef>()
            m["on"].asMap().orEmpty().forEach { (ev, a) ->
                if (ev !in spec.events) { err("UNKNOWN_EVENT", "$np.on.$ev", "'$type' has no '$ev' event"); return@forEach }
                val am = a.asMap() ?: run { err("TYPE", "$np.on.$ev", "Expected {action,args}"); return@forEach }
                strictKeys(am, setOf("action", "args"), "$np.on.$ev")
                val aid = am["action"].asStr().orEmpty()
                val aspec = ThemeActions.all[aid]
                if (aspec == null) { err("UNKNOWN_ACTION", "$np.on.$ev", "Unregistered action '$aid'"); return@forEach }
                if (aspec.screens.isNotEmpty() && ref.id !in aspec.screens) err("ACTION_SCREEN", "$np.on.$ev", "'$aid' is not available on ${ref.id}")
                val args = am["args"].asMap().orEmpty()
                ThemeActions.validateArgs(aspec, args)?.let { err("ACTION_ARGS", "$np.on.$ev.args", it) }
                args.values.filterIsInstance<String>().forEach { s -> ThemeBinding.paths(s).forEach { checkPath(it, ref.id, scope, "$np.on.$ev.args") } }
                if (aid.startsWith("ui.")) { val k = args["key"].asStr().orEmpty(); if (!Regex("^[a-zA-Z][a-zA-Z0-9]{0,30}$").matches(k)) err("UI_KEY", "$np.on.$ev.args.key", "ui keys are simple identifiers") }
                on[ev] = ThemeActionRef(aid, args)
            }
            val variants = m["variants"].asList().orEmpty().mapIndexedNotNull { i, vv ->
                val vm = vv.asMap() ?: run { err("TYPE", "$np.variants[$i]", "Expected object"); return@mapIndexedNotNull null }
                strictKeys(vm, setOf("when", "props"), "$np.variants[$i]")
                ThemeConditions.check(vm["when"])?.let { err("CONDITION", "$np.variants[$i].when", it) }
                val vp = vm["props"].asMap().orEmpty(); checkProps(vp, spec, ref.id, scope, "$np.variants[$i].props")
                ThemeVariantProps(vm["when"].asMap().orEmpty(), vp)
            }
            val childrenRaw = m["children"].asList().orEmpty()
            if (childrenRaw.isNotEmpty() && !spec.acceptsChildren) err("CHILDREN", np, "'$type' cannot have children")
            val children = childrenRaw.mapIndexedNotNull { i, c -> node(c, "$np.children[$i]", depth + 1, scope, ids) }
            val a11y = m["a11y"].asMap()?.let { strictKeys(it, setOf("label"), "$np.a11y"); it["label"].asStr() }
            a11y?.let { ThemeBinding.check(it)?.let { e -> err("BINDING", "$np.a11y", e) } }
            return ThemeNode(id, type, props, repeat, cond, on, children, variants, a11y, np)
        }
        val variants = raw["variants"].asList().orEmpty().mapIndexedNotNull { i, v ->
            val vm = v.asMap() ?: return@mapIndexedNotNull null
            strictKeys(vm, setOf("when", "root"), "$p.variants[$i]")
            ThemeConditions.check(vm["when"])?.let { err("CONDITION", "$p.variants[$i].when", it) }
            count = 0
            node(vm["root"], "$p.variants[$i].root", 1, emptySet(), mutableSetOf())?.let { vm["when"].asMap().orEmpty() to it }
        }
        count = 0
        val root = node(raw["root"], "$p.root", 1, emptySet(), mutableSetOf()) ?: return null
        return ThemeScreen(ref.id, variants, root)
    }

    private fun checkConditionPaths(c: Any?, screen: String, aliases: Set<String>, path: String) {
        val m = c.asMap() ?: return
        m.forEach { (k, v) ->
            when (k) {
                "exists", "truthy" -> (v as? String)?.let { checkPath(it, screen, aliases, path) }
                "eq", "neq", "gt", "lt" -> (v.asList()?.firstOrNull() as? String)?.let { checkPath(it, screen, aliases, path) }
                "not" -> checkConditionPaths(v, screen, aliases, path)
                "all", "any" -> v.asList()?.forEach { checkConditionPaths(it, screen, aliases, path) }
                "action" -> if (v !is String || v !in ThemeActions.all) err("UNKNOWN_ACTION", path, "Unregistered action '$v'")
            }
        }
    }

    private fun checkPath(p: String, screen: String, aliases: Set<String>, where: String) {
        if (!ThemeBinding.isPath(p)) { err("BINDING", where, "Invalid data path '$p'"); return }
        val root = ThemeDataKeys.rootOf(p)
        if (root in aliases) return
        val screens = ThemeDataKeys.ROOTS[root]
        if (screens == null) err("UNKNOWN_DATA", where, "Unknown data root '$root'")
        else if (screens.isNotEmpty() && screen !in screens) err("DATA_SCREEN", where, "'$root.*' is not provided on $screen")
    }

    private fun checkProps(props: Map<String, Any?>, spec: ComponentSpec, screen: String, aliases: Set<String>, path: String) {
        for ((k, v) in props) {
            val ps = ThemeCatalogue.COMMON[k] ?: spec.props[k]
            if (ps == null) { err("UNKNOWN_PROPERTY", "$path.$k", "'${spec.type}' has no property '$k'"); continue }
            checkValue(v, ps, screen, aliases, "$path.$k")
        }
    }

    private fun checkValue(raw: Any?, ps: PropSpec, screen: String, aliases: Set<String>, path: String) {
        if (raw is String && ThemeBinding.hasTemplate(raw)) {
            if (!ps.bindable) { err("NOT_BINDABLE", path, "Property cannot be bound"); return }
            ThemeBinding.check(raw)?.let { err("BINDING", path, it); return }
            ThemeBinding.paths(raw).forEach { checkPath(it, screen, aliases, path) }
            return
        }
        val v = if (raw is String && raw.startsWith("$")) ThemeBinding.token(raw, tokens).also {
            if (it == null) err("TOKEN_MISSING", path, "Unknown token '$raw'")
        } ?: return else raw
        val ok: String? = when (ps.kind) {
            PropKind.COLOR -> if (v is String && (COLOR.matches(v) || v == "transparent")) null else "expected #RRGGBB/#AARRGGBB colour"
            PropKind.DIM -> when { v == "fill" || v == "wrap" -> null; v is Number && v.toDouble() in 0.0..4000.0 -> null; v is String && Regex("^\\d{1,3}%$").matches(v) -> null; else -> "expected dp, \"fill\", \"wrap\" or \"NN%\"" }
            PropKind.NUMBER -> if (v is Number && v.toDouble() in ps.min..ps.max) null else "expected number in ${ps.min}..${ps.max}"
            PropKind.STRING -> if (v is String && v.length <= 2000) null else "expected text ≤ 2000 chars"
            PropKind.BOOL -> if (v is Boolean) null else "expected true/false"
            PropKind.ENUM -> if (v is String && v in ps.enumValues) null else "expected one of ${ps.enumValues}"
            PropKind.ICON -> if (v is String && (v in ThemeCatalogue.ICONS || checkAsset(v))) null else "unknown icon '$v'"
            PropKind.SRC -> if (v is String && checkAsset(v)) null else "image src must be asset://<declared asset> or a data binding"
            PropKind.EDGES -> when {
                v is Number && v.toDouble() in 0.0..1000.0 -> null
                v is List<*> && (v.size == 2 || v.size == 4) && v.all { it is Number && it.toDouble() in 0.0..1000.0 } -> null
                else -> "expected number, [h,v] or [start,top,end,bottom]"
            }
            PropKind.BORDER -> {
                val b = v.asMap()
                if (b == null) "expected {width,color}"
                else if (b.keys.any { it !in setOf("width", "color") }) "border has unknown keys"
                else if ((ThemeBinding.token(b["width"], tokens).asNum() ?: -1.0) !in 0.0..20.0) "border.width must be 0–20"
                else colorOk(ThemeBinding.token(b["color"], tokens))
            }
            PropKind.GRADIENT -> when {
                v is String -> colorOk(v)
                v is Map<*, *> -> {
                    val g = v.asMap()!!
                    val cols = g["colors"].asList()
                    when {
                        g.keys.any { it !in setOf("type", "colors", "stops", "angle") } -> "gradient has unknown keys"
                        g["type"] !in setOf("vertical", "horizontal", "radial", "linear") -> "gradient.type must be vertical|horizontal|radial|linear"
                        cols == null || cols.size !in 2..8 -> "gradient needs 2–8 colours"
                        else -> cols.firstNotNullOfOrNull { colorOk(ThemeBinding.token(it, tokens)) }
                            ?: g["stops"].asList()?.let { st -> if (st.size != cols.size || st.any { (it.asNum() ?: -1.0) !in 0.0..1.0 }) "stops must match colours, 0–1" else null }
                    }
                }
                else -> "expected colour or gradient"
            }
            PropKind.ANY -> null
        }
        ok?.let { err("PROPERTY_VALUE", path, it) }
    }

    private fun colorOk(v: Any?): String? = if (v is String && (COLOR.matches(v) || v == "transparent")) null else "invalid colour '$v'"

    private fun checkAsset(v: String): Boolean {
        if (!v.startsWith("asset://")) return false
        val p = v.removePrefix("asset://")
        return p in assetPaths
    }
}
