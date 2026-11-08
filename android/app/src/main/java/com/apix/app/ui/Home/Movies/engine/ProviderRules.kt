package com.apix.app.ui.Home.Movies.engine

import com.google.gson.annotations.SerializedName

data class MoviesConfig(
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("timpdEnabled") val timpdEnabled: Boolean = true,
    @SerializedName("vidyEnabled") val vidyEnabled: Boolean = true,
    @SerializedName("vixsrcEnabled") val vixsrcEnabled: Boolean = true,
    @SerializedName("playerType") val playerType: String = "kt",
    @SerializedName("timpdKeys") val timpdKeys: List<String> = emptyList(),
    @SerializedName("providers") val providers: List<ProviderRule> = emptyList(),
)

/** Declarative only: never execute administrator-supplied JavaScript/eval. */
data class ProviderRule(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("url") val url: String = "",
    @SerializedName("headers") val headers: Map<String, String> = emptyMap(),
    @SerializedName("steps") val steps: List<ExtractionStep> = emptyList(),
)

data class ExtractionStep(
    @SerializedName("type") val type: String = "direct",
    @SerializedName("url") val url: String = "",
    @SerializedName("method") val method: String = "GET",
    @SerializedName("headers") val headers: Map<String, String> = emptyMap(),
    @SerializedName("body") val body: String = "",
    @SerializedName("selector") val selector: String = "",
    @SerializedName("attribute") val attribute: String = "href",
    @SerializedName("pattern") val pattern: String = "",
    @SerializedName("group") val group: Int = 1,
    @SerializedName("path") val path: String = "",
    @SerializedName("decoder") val decoder: String = "base64",
    @SerializedName("follow") val follow: Boolean = false,
    @SerializedName("quality") val quality: Int = 0,
)

/** Pure helpers shared by extraction and executable JVM tests. */
object RuleTransforms {
    fun decode(input: String, decoder: String): String = when (decoder.lowercase()) {
        "base64", "padding" -> {
            val value = input.trim().replace('-', '+').replace('_', '/').filterNot { it.isWhitespace() }
            require(value.length <= 2_000_000) { "Encoded link too large" }
            String(java.util.Base64.getDecoder().decode(value.padEnd((value.length + 3) / 4 * 4, '=')), Charsets.UTF_8)
        }
        "rot13" -> input.map { c -> when (c) {
            in 'a'..'z' -> ('a'.code + (c.code - 'a'.code + 13) % 26).toChar()
            in 'A'..'Z' -> ('A'.code + (c.code - 'A'.code + 13) % 26).toChar()
            else -> c
        } }.joinToString("")
        "reverse" -> input.reversed()
        else -> error("Unknown decoder: $decoder")
    }

    /** Dean Edwards P.A.C.K.E.R expansion without executing the packed payload. */
    fun unpack(script: String): String {
        require(script.length <= 2_000_000)
        val packed = Regex("""(?s)\}\s*\(\s*(['"])((?:\\.|(?!\1).)*)\1\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(['"])((?:\\.|(?!\5).)*)\5\.split\(['"]\|['"]\)""").find(script)
            ?: return script
        val radix = packed.groupValues[3].toInt()
        val count = packed.groupValues[4].toInt()
        require(radix in 2..62 && count in 0..10_000)
        val words = unescape(packed.groupValues[6]).split('|')
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        fun token(n: Int): String {
            if (n == 0) return "0"
            var v = n; var result = ""
            while (v > 0) { result = alphabet[v % radix] + result; v /= radix }
            return result
        }
        val replacements = (0 until count).associate { token(it) to words.getOrNull(it).orEmpty() }
        return Regex("\\b[0-9A-Za-z]+\\b").replace(unescape(packed.groupValues[2])) {
            replacements[it.value]?.takeIf(String::isNotBlank) ?: it.value
        }
    }

    fun unescape(value: String): String = value.replace("\\/", "/").replace("\\'", "'")
        .replace("\\\"", "\"").replace("\\\\", "\\")

    fun httpUrl(base: String, candidate: String): String? = runCatching {
        val uri = java.net.URI(base).resolve(candidate.trim().replace("&amp;", "&"))
        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank() || uri.userInfo != null) null
        else uri.toString()
    }.getOrNull()
}