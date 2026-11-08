package com.apix.app.ui.Home.Movies.engine

import com.apix.app.ui.Home.Movies.data.ApixItem
import java.net.URLEncoder

/** Per-provider variables. Values may be strings, numbers, maps or bounded lists. */
class RuleScope(
    val item: ApixItem,
    val season: Int?,
    val episode: Int?,
) {
    val values: MutableMap<String, Any?> = linkedMapOf(
        "title" to item.title,
        "titleEncoded" to encode(item.title),
        "titles" to (listOf(item.title) + item.altTitles).distinct(),
        "id" to item.tmdbId.toString(),
        "tmdbId" to item.tmdbId.toString(),
        "imdbId" to item.imdbId,
        "aniListId" to item.aniListId.toString(),
        "year" to item.year,
        "kind" to item.kind.name.lowercase(),
        "season" to (season ?: 1).toString(),
        "episode" to (episode ?: 1).toString(),
    )

    fun lookup(path: String): Any? {
        val clean = path.removePrefix("vars.").trim()
        if (values.containsKey(clean)) return values[clean]
        var current: Any? = values
        clean.split('.').filter(String::isNotBlank).forEach { key ->
            current = when (val value = current) {
                is Map<*, *> -> value[key]
                is List<*> -> key.toIntOrNull()?.let { value.getOrNull(it) }
                else -> null
            }
        }
        return current
    }

    fun resolve(template: String): String {
        if (template.isEmpty()) return template
        var result = DOLLAR_TOKEN.replace(template) { match ->
            stringify(lookup(match.groupValues[1]))
        }
        // Backwards-compatible APiX v1 tokens.
        val legacy = mapOf(
            "title" to item.title,
            "id" to item.tmdbId.toString(),
            "season" to (season ?: 1).toString(),
            "episode" to (episode ?: 1).toString(),
            "year" to item.year,
        )
        legacy.forEach { (key, value) -> result = result.replace("{$key}", value) }
        result = result.replace("{title:url}", encode(item.title))
        return result
    }

    fun resolveValue(expression: String): Any? {
        val trimmed = expression.trim()
        val exact = EXACT_DOLLAR_TOKEN.matchEntire(trimmed)
        if (exact != null) return lookup(exact.groupValues[1])
        return resolve(expression)
    }

    fun save(name: String, value: Any?) {
        if (name.isNotBlank()) values[name] = value
    }

    private fun stringify(value: Any?): String = stringifyValue(value)

    companion object {
        fun stringifyValue(value: Any?): String = when (value) {
        null -> ""
        is Map<*, *> -> org.json.JSONObject(value.entries.associate { it.key.toString() to it.value }).toString()
        is List<*> -> org.json.JSONArray(value).toString()
        else -> value.toString()
    }

        private val DOLLAR_TOKEN = Regex("\\$\\{([A-Za-z0-9_.-]+)}")
        private val EXACT_DOLLAR_TOKEN = Regex("\\$\\{([A-Za-z0-9_.-]+)}")
        fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
