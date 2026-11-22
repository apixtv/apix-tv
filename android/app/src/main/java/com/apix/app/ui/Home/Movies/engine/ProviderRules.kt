package com.apix.app.ui.Home.Movies.engine

import com.google.gson.annotations.SerializedName

/** Top-level remote configuration. Kept backwards compatible with the v1 panel schema. */
data class MoviesConfig(
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("schemaVersion") val schemaVersion: Int = 1,
    @SerializedName("timpdEnabled") val timpdEnabled: Boolean = true,
    @SerializedName("vidyEnabled") val vidyEnabled: Boolean = true,
    @SerializedName("vixsrcEnabled") val vixsrcEnabled: Boolean = true,
    @SerializedName("playerType") val playerType: String = "kt",
    @SerializedName("timpdKeys") val timpdKeys: List<String> = emptyList(),
    @SerializedName("providers") val providers: List<ProviderRule> = emptyList(),
    /** Independent subtitle engines controlled by the same remote config. */
    @SerializedName("subtitleEngines") val subtitleEngines: SubtitleEnginesConfig = SubtitleEnginesConfig(),
    /** Engine 3 is a local GitHub/Vega source manager, not a Worker client. */
    @SerializedName("movieEngine3") val movieEngine3: MovieEngine3Config = MovieEngine3Config(),
    /** Engine 3 is the only source of Vega repository configuration. */
    @SerializedName("movieEngine3") val movieEngine3: MovieEngine3Config = MovieEngine3Config(),
) {
    /** Backwards-compatible adapter for the existing Vega repository/runtime classes. */
    val vegaSources: VegaSourcesConfig
        get() {
            val urls = (movieEngine3.sourceRepositories.ifEmpty { listOf(movieEngine3.sourceRepositoryUrl) })
                .map { it.trim().removeSuffix(".git").trimEnd('/') }
                .filter { it.startsWith("https://github.com/") }
                .distinct()
                .take(10)
            return VegaSourcesConfig(
                enabled = movieEngine3.enabled,
                repositoryUrl = urls.firstOrNull().orEmpty(),
                repositories = urls,
            )
        }

/** Only public GitHub repository roots are accepted; no credentials or Worker URLs. */
data class VegaSourcesConfig(
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("repositoryUrl") val repositoryUrl: String = "https://github.com/Zenda-Cross/vega-providers",
    @SerializedName("repositories") val repositories: List<String> = emptyList(),
    @SerializedName("branch") val branch: String = "main",
    @SerializedName("refreshHours") val refreshHours: Int = 12,
) {
    fun repositoryConfigs(): List<VegaSourcesConfig> {
        require(enabled) { "مصادر Vega معطّلة من لوحة الإدارة" }
        val urls = (repositories.ifEmpty { listOf(repositoryUrl) })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(10)
        require(urls.isNotEmpty()) { "لم يتم ضبط أي رابط لمستودع Vega في محرك المصادر 3" }
        return urls.map { copy(repositoryUrl = it, repositories = listOf(it)) }
            .onEach { it.validatedArchiveUrl() }
    }

    fun validatedArchiveUrl(): String {
        require(enabled) { "مصادر Vega معطّلة من لوحة الإدارة" }
        val raw = repositoryUrl.trim().removeSuffix(".git").trimEnd('/')
        val repo = if (raw.startsWith("https://github.com/")) raw.removePrefix("https://github.com/") else raw
        require(!raw.contains("://") || raw.startsWith("https://github.com/")) { "مستودع Vega يجب أن يكون على GitHub عبر HTTPS" }
        require(Regex("^[A-Za-z0-9_.-]{1,39}/[A-Za-z0-9_.-]{1,100}$").matches(repo)) { "مستودع Vega غير صالح: $repositoryUrl" }
        val safeBranch = branch.trim()
        require(safeBranch.length in 1..120 && safeBranch.matches(Regex("^[A-Za-z0-9._/-]+$")) &&
            !safeBranch.startsWith('/') && !safeBranch.endsWith('/') && !safeBranch.contains("..") && !safeBranch.contains("//")) {
            "اسم فرع Vega غير صالح"
        }
        val encodedBranch = safeBranch.split('/').joinToString("/") { android.net.Uri.encode(it) }
        return "https://codeload.github.com/$repo/zip/refs/heads/$encodedBranch"
    }

    fun refreshIntervalMs(): Long = refreshHours.coerceIn(12, 168) * 60L * 60L * 1000L
}

/** Local source repositories configured from the admin panel. */
data class MovieEngine3Config(
    @SerializedName("enabled") val enabled: Boolean = false,
    @SerializedName(value = "sourceRepositoryUrls", alternate = ["sourceRepositories"]) val sourceRepositories: List<String> = emptyList(),
    /** Legacy single-repository field retained for old config rows. */
    @SerializedName("sourceRepositoryUrl") val sourceRepositoryUrl: String = "",
    @SerializedName(value = "showVegaSettings", alternate = ["showVegaSettingsButton"]) val showVegaSettingsButton: Boolean = false,
    /** Legacy Worker URLs are kept for migration only and are never contacted. */
    @SerializedName(value = "workers", alternate = ["urls", "workerUrls"])
    val workers: List<String> = emptyList(),
    @SerializedName("maxAttemptsPerWorker") val maxAttemptsPerWorker: Int = 2,
    @SerializedName("timeoutMs") val timeoutMs: Long = 18_000L,
    @SerializedName("maxTotalMs") val maxTotalMs: Long = 60_000L,
)


/** Subtitle-engine switches and fallback configuration delivered by the Control Panel. */
data class SubtitleEnginesConfig(
    @SerializedName("internal") val internalEngine: SubtitleInternalConfig = SubtitleInternalConfig(),
    @SerializedName("worker") val worker: SubtitleWorkerConfig = SubtitleWorkerConfig(),
    @SerializedName("requiredLanguages") val requiredLanguages: List<String> = listOf("ar", "en"),
    @SerializedName("maxPerLanguage") val maxPerLanguage: Int = 20,
)

data class SubtitleInternalConfig(
    @SerializedName("enabled") val enabled: Boolean = true,
)

data class SubtitleWorkerConfig(
    @SerializedName("enabled") val enabled: Boolean = false,
    /** Base URLs only; the app appends /v1/subtitles automatically. */
    @SerializedName("urls") val urls: List<String> = emptyList(),
)

/** A declarative provider. Remote JSON describes data transformations; it never supplies code. */
data class ProviderRule(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("enabled") val enabled: Boolean = true,
    /** Content kinds supported by this provider: movie, series, anime. Empty means all. */
    @SerializedName(value = "mediaTypes", alternate = ["types", "kinds"]) val mediaTypes: List<String> = listOf("movie", "series", "anime"),
    @SerializedName("url") val url: String = "",
    @SerializedName("headers") val headers: Map<String, String> = emptyMap(),
    /** Legacy v1 pipeline. */
    @SerializedName("steps") val steps: List<ExtractionStep> = emptyList(),
    /** V2 pipeline. If non-empty it takes precedence over steps. */
    @SerializedName("workflow") val workflow: List<ExtractionStep> = emptyList(),
    @SerializedName("timeoutMs") val timeoutMs: Long = 75_000L,
    @SerializedName("maxResults") val maxResults: Int = 30,
)

/**
 * One declarative operation. Defaults preserve old JSON files. Supported operations are
 * request/http, html, json/rest, regex, decode, unpack, set, foreach, filter, direct,
 * host_extractor, webview and cloudflare (ordinary WebView only; no challenge bypass).
 */
data class ExtractionStep(
    @SerializedName("id") val id: String = "",
    @SerializedName("type") val type: String = "direct",
    @SerializedName("url") val url: String = "",
    @SerializedName("method") val method: String = "GET",
    @SerializedName("headers") val headers: Map<String, String> = emptyMap(),
    @SerializedName("body") val body: String = "",
    @SerializedName("bodyType") val bodyType: String = "raw",
    @SerializedName("contentType") val contentType: String = "",
    @SerializedName("query") val query: Map<String, String> = emptyMap(),
    @SerializedName("form") val form: Map<String, String> = emptyMap(),
    @SerializedName("selector") val selector: String = "",
    @SerializedName("attribute") val attribute: String = "href",
    @SerializedName("absolute") val absolute: Boolean = false,
    @SerializedName("pattern") val pattern: String = "",
    @SerializedName("group") val group: Int = 1,
    @SerializedName("path") val path: String = "",
    @SerializedName("decoder") val decoder: String = "base64",
    /** Parameters for payload decoding only (for example AES key/IV); never DRM license keys. */
    @SerializedName("decoderOptions") val decoderOptions: Map<String, String> = emptyMap(),
    @SerializedName("follow") val follow: Boolean = false,
    @SerializedName("quality") val quality: Int = 0,
    @SerializedName("save") val save: String = "",
    @SerializedName("multiple") val multiple: Boolean = false,
    @SerializedName("items") val items: String = "",
    @SerializedName("as") val itemAlias: String = "item",
    @SerializedName("steps") val steps: List<ExtractionStep> = emptyList(),
    @SerializedName("maxResults") val maxResults: Int = 30,
    @SerializedName("timeoutMs") val timeoutMs: Long = 20_000L,
    @SerializedName("condition") val condition: String = "",
    @SerializedName("operator") val operator: String = "exists",
    @SerializedName("expected") val expected: String = "",
    @SerializedName("negate") val negate: Boolean = false,
)

/** Validation intentionally rejects unsafe schemes and unbounded work before network access. */
object ProviderRuleValidator {
    const val MAX_PROVIDERS = 50
    const val MAX_STEPS = 40
    const val MAX_LOOP_DEPTH = 4
    const val MAX_RESULTS = 30
    const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024

    private fun isSafeHeader(name: String, value: String): Boolean =
        name.isNotBlank() && name.length <= 128 && name.matches(Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")) &&
            value.length <= 8_192 && !value.contains('\r') && !value.contains('\n')

    private fun isSafeUrlTemplate(raw: String, requireAbsolute: Boolean): Boolean = runCatching {
        val safe = raw
            .replace(Regex("\\$\\{[^}]+}"), "value")
            .replace(Regex("\\{(?:title(?::url)?|id|season|episode|year)}"), "value")
        if (requireAbsolute) {
            val uri = java.net.URI(safe)
            uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
        } else RuleTransforms.httpUrl("https://apix-validation.invalid/", safe) != null
    }.getOrDefault(false)

    fun validate(provider: ProviderRule): List<String> {
        val errors = mutableListOf<String>()
        if (provider.id.isBlank()) errors += "provider.id is required"
        if (provider.id.length > 100 || provider.name.length > 120) errors += "provider id/name is too long"
        if (provider.mediaTypes.size > 3 || provider.mediaTypes.any { it.lowercase() !in setOf("movie", "series", "anime") }) errors += "mediaTypes must contain movie, series or anime"
        if (provider.url.isBlank()) errors += "provider.url is required"
        else if (!isSafeUrlTemplate(provider.url, requireAbsolute = true)) errors += "provider.url must be an HTTP(S) URL"
        if (provider.headers.size > 50) errors += "too many provider headers"
        provider.headers.forEach { (key, value) ->
            if (!isSafeHeader(key, value)) errors += "invalid provider header"
        }
        if (provider.timeoutMs !in 5_000L..120_000L) errors += "timeoutMs must be 5000..120000"
        if (provider.maxResults !in 1..MAX_RESULTS) errors += "maxResults must be 1..$MAX_RESULTS"
        val pipeline = provider.workflow.ifEmpty { provider.steps }
        var totalSteps = 0
        val supportedTypes = setOf(
            "request", "http", "html", "css", "json", "jsonpath", "rest", "regex",
            "decode", "unpack", "set", "variable", "foreach", "for_each", "loop",
            "filter", "follow", "direct", "emit", "host_extractor", "webview",
            "cloudflare", "drm_info", "drm_detect",
        )
        fun walk(steps: List<ExtractionStep>, depth: Int) {
            if (depth > MAX_LOOP_DEPTH) {
                errors += "workflow nesting exceeds $MAX_LOOP_DEPTH"
                return
            }
            steps.forEach { step ->
                totalSteps++
                if (totalSteps > MAX_STEPS * 4) errors += "total workflow definition exceeds ${MAX_STEPS * 4} steps"
                if (step.type.lowercase() !in supportedTypes) errors += "unsupported step type: ${step.type}"
                if (step.id.length > 100 || step.url.length > 4_000) errors += "step id/url is too long"
                if (step.type.lowercase() in setOf("request", "http", "rest") &&
                    step.method.uppercase() !in setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")) {
                    errors += "unsupported HTTP method: ${step.method}"
                }
                if (step.bodyType.lowercase() !in setOf("raw", "form", "form_urlencoded", "form-urlencoded", "json", "none", "empty")) {
                    errors += "unsupported bodyType: ${step.bodyType}"
                }
                if (step.url.isNotBlank() && !isSafeUrlTemplate(step.url, requireAbsolute = false)) errors += "step URL must be relative or HTTP(S)"
                if (step.headers.size > 50) errors += "too many step headers"
                step.headers.forEach { (key, value) -> if (!isSafeHeader(key, value)) errors += "invalid step header" }
                if (step.body.length > 512_000) errors += "step body is too large"
                if (step.form.size > 100 || step.query.size > 100) errors += "too many form/query parameters"
                if (step.decoderOptions.size > 20 || step.decoderOptions.values.any { it.length > 8_192 }) errors += "decoder options exceed limits"
                if (step.pattern.length > 4_000) errors += "regex is too large"
                if (step.selector.length > 1_000) errors += "selector is too large"
                if (step.maxResults !in 1..MAX_RESULTS) errors += "step maxResults must be 1..$MAX_RESULTS"
                if (step.timeoutMs !in 1_000L..60_000L) errors += "step timeoutMs must be 1000..60000"
                val regexExpression = when {
                    step.type.equals("regex", true) -> step.pattern
                    step.type.equals("filter", true) && step.operator.equals("regex", true) -> step.expected
                    else -> ""
                }
                if (regexExpression.isNotBlank()) {
                    if (regexExpression.length > 4_000) errors += "regex is too large"
                    val risky = Regex("\\([^)]*[+*][^)]*\\)[+*]|(?:\\.\\*){2,}").containsMatchIn(regexExpression)
                    if (risky) errors += "regex uses a potentially catastrophic nested quantifier"
                    runCatching { Regex(regexExpression) }.onFailure { errors += "invalid regex pattern" }
                }
                walk(step.steps, depth + 1)
            }
        }
        if (pipeline.size > MAX_STEPS) errors += "too many top-level steps (max $MAX_STEPS)"
        walk(pipeline, 1)
        return errors.distinct()
    }
}

/** Small, deterministic transformations. No arbitrary JavaScript or downloaded bytecode. */
object RuleTransforms {
    fun decode(input: String, decoder: String): String = decode(input, decoder, emptyMap())

    fun decode(input: String, decoder: String, options: Map<String, String>): String = when (decoder.lowercase()) {
        "base64", "base64url", "padding" -> {
            val value = input.trim().replace('-', '+').replace('_', '/')
                .filterNot { it.isWhitespace() }
            require(value.length <= 2_000_000) { "Encoded value too large" }
            val padded = value.padEnd((value.length + 3) / 4 * 4, '=')
            String(java.util.Base64.getDecoder().decode(padded), Charsets.UTF_8)
        }
        "base64_twice" -> decode(decode(input, "base64"), "base64")
        "voe_f7" -> decodeVoeF7(input)
        "rot13" -> input.map { c -> when (c) {
            in 'a'..'z' -> ('a'.code + (c.code - 'a'.code + 13) % 26).toChar()
            in 'A'..'Z' -> ('A'.code + (c.code - 'A'.code + 13) % 26).toChar()
            else -> c
        } }.joinToString("")
        "reverse" -> input.reversed()
        "hex" -> {
            val clean = input.trim().removePrefix("0x").replace(" ", "")
            require(clean.length % 2 == 0 && clean.length <= 2_000_000) { "Invalid hex value" }
            val bytes = ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            String(bytes, Charsets.UTF_8)
        }
        "url", "urldecode" -> java.net.URLDecoder.decode(input, "UTF-8")
        "aes_cbc_base64", "aes_cbc_hex", "aes_ecb_base64", "aes_gcm_base64", "aes_openssl" ->
            decryptAesPayload(input, decoder.lowercase(), options)
        "html", "html_entity" -> input
            .replace("&amp;", "&", true).replace("&quot;", "\"", true)
            .replace("&#39;", "'", true).replace("&apos;", "'", true)
            .replace("&lt;", "<", true).replace("&gt;", ">", true)
        "json_string" -> runCatching { org.json.JSONTokener(input).nextValue().toString() }
            .getOrElse { input }
        else -> error("Unknown decoder: $decoder")
    }


    /**
     * AES helpers for website/API payload obfuscation. Parameters must be supplied by the
     * provider workflow. This is not used for media DRM or key-system/license processing.
     * Supported modes: CBC/PKCS5Padding, ECB/PKCS5Padding, GCM/NoPadding, and OpenSSL
     * Salted__ AES-256-CBC passphrase payloads.
     */
    private fun decryptAesPayload(input: String, mode: String, options: Map<String, String>): String {
        val output = options["output"]?.lowercase() ?: "utf8"
        val encrypted: ByteArray
        val keyBytes: ByteArray
        val ivBytes: ByteArray?
        val transformation: String
        when (mode) {
            "aes_openssl" -> {
                val packed = decodeBytes(input, "base64url")
                require(packed.size >= 16 && String(packed, 0, 8, Charsets.US_ASCII) == "Salted__") {
                    "Invalid OpenSSL salted payload"
                }
                val passphrase = options["passphrase"]?.toByteArray(Charsets.UTF_8)
                    ?: error("AES passphrase is required")
                val salt = packed.copyOfRange(8, 16)
                val material = evpBytesToKey(passphrase, salt, 48)
                keyBytes = material.copyOfRange(0, 32)
                ivBytes = material.copyOfRange(32, 48)
                encrypted = packed.copyOfRange(16, packed.size)
                transformation = "AES/CBC/PKCS5Padding"
            }
            else -> {
                val inputEncoding = if (mode == "aes_cbc_hex") "hex" else options["inputEncoding"] ?: "base64url"
                encrypted = decodeBytes(input, inputEncoding)
                keyBytes = decodeBytes(options["key"] ?: error("AES key is required"), options["keyEncoding"] ?: "utf8")
                ivBytes = options["iv"]?.let { decodeBytes(it, options["ivEncoding"] ?: "utf8") }
                transformation = when (mode) {
                    "aes_ecb_base64" -> "AES/ECB/PKCS5Padding"
                    "aes_gcm_base64" -> "AES/GCM/NoPadding"
                    else -> "AES/CBC/PKCS5Padding"
                }
            }
        }
        require(keyBytes.size in setOf(16, 24, 32)) { "AES key must be 16, 24 or 32 bytes" }
        val cipher = javax.crypto.Cipher.getInstance(transformation)
        val secretKey = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
        when {
            transformation.startsWith("AES/ECB") -> cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secretKey)
            transformation.startsWith("AES/GCM") -> {
                val iv = ivBytes ?: error("AES-GCM IV is required")
                require(iv.size in 12..16) { "AES-GCM IV must be 12..16 bytes" }
                val tagBits = options["tagBits"]?.toIntOrNull() ?: 128
                require(tagBits in setOf(96, 104, 112, 120, 128)) { "Invalid GCM tag size" }
                cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secretKey, javax.crypto.spec.GCMParameterSpec(tagBits, iv))
            }
            else -> {
                val iv = ivBytes ?: error("AES-CBC IV is required")
                require(iv.size == 16) { "AES-CBC IV must be 16 bytes" }
                cipher.init(javax.crypto.Cipher.DECRYPT_MODE, secretKey, javax.crypto.spec.IvParameterSpec(iv))
            }
        }
        val plain = cipher.doFinal(encrypted)
        return when (output) {
            "base64" -> java.util.Base64.getEncoder().encodeToString(plain)
            "hex" -> plain.joinToString("") { "%02x".format(it) }
            else -> String(plain, Charsets.UTF_8)
        }
    }

    private fun decodeBytes(value: String, encoding: String): ByteArray = when (encoding.lowercase()) {
        "hex" -> {
            val clean = value.trim().removePrefix("0x").replace(" ", "")
            require(clean.length % 2 == 0 && clean.length <= 4_000_000) { "Invalid hex value" }
            ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }
        "base64", "base64url" -> {
            val clean = value.trim().replace('-', '+').replace('_', '/').filterNot(Char::isWhitespace)
            require(clean.length <= 4_000_000) { "Encoded value too large" }
            java.util.Base64.getDecoder().decode(clean.padEnd((clean.length + 3) / 4 * 4, '='))
        }
        else -> value.toByteArray(Charsets.UTF_8)
    }

    /** OpenSSL EVP_BytesToKey (MD5), used only for legacy website payload encodings. */
    private fun evpBytesToKey(password: ByteArray, salt: ByteArray, length: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        var previous = ByteArray(0)
        while (output.size() < length) {
            val digest = java.security.MessageDigest.getInstance("MD5")
            digest.update(previous)
            digest.update(password)
            digest.update(salt)
            previous = digest.digest()
            output.write(previous)
        }
        return output.toByteArray().copyOf(length)
    }

    /** Voe-style obfuscated player JSON decoder (site payload only; not DRM content keys). */
    private fun decodeVoeF7(input: String): String {
        require(input.length <= 1_000_000) { "Encoded value too large" }
        fun rot13(value: String) = value.map { c -> when (c) {
            in 'a'..'z' -> ('a'.code + (c.code - 'a'.code + 13) % 26).toChar()
            in 'A'..'Z' -> ('A'.code + (c.code - 'A'.code + 13) % 26).toChar()
            else -> c
        } }.joinToString("")
        val patterns = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")
        val normalized = patterns.fold(rot13(input)) { current, pattern -> current.replace(pattern, "_") }
            .replace("_", "")
        val first = decode(normalized, "base64")
        val shifted = first.map { (it.code - 3).toChar() }.joinToString("")
        return decode(shifted.reversed(), "base64")
    }

    /** Expand Dean Edwards P.A.C.K.E.R text without executing the script. */
    fun unpack(script: String): String {
        require(script.length <= 2_000_000) { "Packed script too large" }
        val packed = Regex("""(?s)\}\s*\(\s*(['"])((?:\\.|(?!\1).)*)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])((?:\\.|(?!\5).)*)\5\.split\(['"]\|['"]\)""").find(script)
            ?: return script
        val radix = packed.groupValues[3].toIntOrNull() ?: return script
        val count = packed.groupValues[4].toIntOrNull() ?: return script
        if (radix !in 2..62 || count !in 0..10_000) return script
        val words = unescape(packed.groupValues[6]).split('|')
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        fun token(number: Int): String {
            if (number == 0) return "0"
            var current = number
            var result = ""
            while (current > 0) {
                result = alphabet[current % radix] + result
                current /= radix
            }
            return result
        }
        val replacements = (0 until count).associate { token(it) to words.getOrNull(it).orEmpty() }
        return Regex("\\b[0-9A-Za-z]+\\b").replace(unescape(packed.groupValues[2])) { match ->
            replacements[match.value]?.takeIf(String::isNotBlank) ?: match.value
        }
    }

    fun unescape(value: String): String = value
        .replace("\\/", "/").replace("\\'", "'").replace("\\\"", "\"")
        .replace("\\\\", "\\").replace("&amp;", "&")

    fun httpUrl(base: String, candidate: String): String? = runCatching {
        val cleaned = candidate.trim().replace("&amp;", "&").replace(" ", "%20")
        if (cleaned.isBlank() || cleaned.startsWith("javascript:", true) || cleaned.startsWith("data:", true)) return null
        val uri = java.net.URI(base).resolve(cleaned)
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.userInfo != null) null
        else uri.toASCIIString()
    }.getOrNull()
}
