package com.apix.app.iptv

data class M3uItem(
    val name: String,
    val url: String,
    val group: String = "عام",
    val logo: String? = null,
    val id: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

object M3uParser {
    fun parse(content: String): List<M3uItem> {
        val result = mutableListOf<M3uItem>()
        var name = ""
        var group = "عام"
        var logo: String? = null
        var id: String? = null
        var headers = linkedMapOf<String, String>()
        val attributes = Regex("([\\w-]+)=\"([^\"]*)\"")
        for (raw in content.lineSequence()) {
            val line = raw.trim().removePrefix("\uFEFF")
            when {
                line.startsWith("#EXTINF", true) -> {
                    val attrs = attributes.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    // Commas inside quoted attributes are not title delimiters.
                    var quoted = false
                    val delimiter = line.indices.firstOrNull { index ->
                        if (line[index] == '"') quoted = !quoted
                        line[index] == ',' && !quoted
                    }
                    name = delimiter?.let { line.substring(it + 1).trim() }.orEmpty().ifBlank { attrs["tvg-name"] ?: "قناة" }
                    group = attrs["group-title"].orEmpty().ifBlank { "عام" }
                    logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                    id = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
                    headers = linkedMapOf()
                }
                line.startsWith("#EXTGRP:", true) -> group = line.substringAfter(':').trim().ifBlank { "عام" }
                line.startsWith("#EXTVLCOPT:", true) -> {
                    val option = line.substringAfter(':').substringBefore('=').lowercase()
                    val key = when (option) {
                        "http-user-agent" -> "User-Agent"
                        "http-referrer", "http-referer" -> "Referer"
                        "http-origin" -> "Origin"
                        "http-cookie" -> "Cookie"
                        else -> null
                    }
                    if (key != null) headers[key] = line.substringAfter('=', "")
                }
                !line.startsWith('#') && line.isNotBlank() && name.isNotBlank() -> {
                    val url = line.substringBefore('|')
                    if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                        line.substringAfter('|', "").split('&').forEach { option ->
                            if ('=' in option) {
                                val key = option.substringBefore('=')
                                val canonical = listOf("User-Agent", "Referer", "Origin", "Cookie").firstOrNull { it.equals(key, true) }
                                if (canonical != null) headers[canonical] = java.net.URLDecoder.decode(option.substringAfter('='), "UTF-8")
                            }
                        }
                        result.add(M3uItem(name, url, group, logo, id, headers.toMap()))
                    }
                    name = ""
                }
            }
        }
        return result
    }
}