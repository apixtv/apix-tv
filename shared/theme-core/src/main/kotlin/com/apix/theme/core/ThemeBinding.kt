package com.apix.theme.core

/**
 * Safe binding grammar (no expressions, no calls):
 *   "{{ path }}"                      → the raw bound value
 *   "{{ path | filter | filter:'x' }}"→ formatted value
 *   "Text {{ a.b }} more"             → string interpolation
 *   "$colors.gold"                    → design-token reference (resolved against tokens.json)
 * Paths: identifier(.identifier){0,12}. Filters: a fixed allow-list.
 */
object ThemeBinding {
    private val PATH = Regex("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+){0,12}$")
    // Every brace is escaped: Android's ICU regex engine rejects an unescaped `}`
    // (the desktop JVM accepts it), which crashed ThemeBinding's initializer on devices.
    private val TEMPLATE = Regex("\\{\\{\\s*([^\\{\\}]{1,200}?)\\s*\\}\\}")
    private val FILTER = Regex("^([a-zA-Z]+)(?::'([^']{0,60})')?$")
    val FILTERS = setOf("time", "upper", "lower", "count", "default", "percent", "number", "year", "first", "isolate")

    fun isPath(p: String) = PATH.matches(p)

    fun hasTemplate(s: String) = s.contains("{{")

    /** Returns null when valid, otherwise the problem. */
    fun check(s: String): String? {
        if (!hasTemplate(s)) return null
        if (s.count { it == '{' } != s.count { it == '}' }) return "unbalanced braces"
        for (m in TEMPLATE.findAll(s)) {
            val parts = m.groupValues[1].split('|').map { it.trim() }
            if (!isPath(parts[0])) return "invalid binding path '${parts[0]}'"
            for (f in parts.drop(1)) {
                val fm = FILTER.matchEntire(f) ?: return "invalid filter '$f'"
                if (fm.groupValues[1] !in FILTERS) return "unknown filter '${fm.groupValues[1]}'"
            }
        }
        val stripped = TEMPLATE.replace(s, "")
        if (stripped.contains("{{") || stripped.contains("}}")) return "malformed template"
        return null
    }

    /** All data paths a string references (for capability/data-key validation). */
    fun paths(s: String): List<String> = TEMPLATE.findAll(s).map { it.groupValues[1].split('|')[0].trim() }.toList()

    fun resolve(value: Any?, data: ThemeDataScope): Any? {
        if (value !is String || !hasTemplate(value)) return value
        val whole = TEMPLATE.matchEntire(value.trim())
        if (whole != null) return apply(whole.groupValues[1], data)
        return TEMPLATE.replace(value) { m -> display(apply(m.groupValues[1], data)) }
    }

    fun resolveString(value: Any?, data: ThemeDataScope): String = display(resolve(value, data))

    private fun apply(expr: String, data: ThemeDataScope): Any? {
        val parts = expr.split('|').map { it.trim() }
        var v: Any? = data.get(parts[0])
        for (f in parts.drop(1)) {
            val fm = FILTER.matchEntire(f) ?: continue
            val arg = fm.groupValues.getOrNull(2)
            v = when (fm.groupValues[1]) {
                "time" -> v.asNum()?.let { formatTime(it.toLong()) } ?: v
                "upper" -> v?.toString()?.uppercase()
                "lower" -> v?.toString()?.lowercase()
                "count" -> when (v) { is Collection<*> -> v.size; is Map<*, *> -> v.size; null -> 0; else -> 1 }
                "default" -> if (v == null || (v is String && v.isEmpty())) arg else v
                "percent" -> v.asNum()?.let { "${(it * 100).toInt()}%" }
                "number" -> v.asNum()?.let { if (it % 1.0 == 0.0) it.toLong().toString() else "%.1f".format(it) }
                "year" -> v?.toString()?.take(4)
                "first" -> v.asList()?.firstOrNull()
                // Unicode First-Strong Isolate so Latin titles/numbers stay intact inside RTL text.
                "isolate" -> v?.let { "\u2068$it\u2069" }
                else -> v
            }
        }
        return v
    }

    fun display(v: Any?): String = when (v) {
        null -> ""
        is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
        else -> v.toString()
    }

    fun formatTime(ms: Long): String {
        val t = (ms.coerceAtLeast(0) / 1000)
        val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    /** Walks a plain Map/List value with a dotted sub-path. */
    fun walk(root: Any?, sub: String): Any? {
        var cur = root
        for (seg in sub.split('.')) {
            cur = when (cur) {
                is Map<*, *> -> cur[seg]
                is List<*> -> seg.toIntOrNull()?.let { cur.getOrNull(it) } ?: if (seg == "size") cur.size else null
                else -> return null
            }
        }
        return cur
    }

    /** "$colors.gold" → tokens["colors"]["gold"]; tokens may reference tokens (bounded). */
    fun token(value: Any?, tokens: Map<String, Any?>): Any? {
        var v = value; var hops = 0
        while (v is String && v.startsWith("$") && v.length > 1 && hops < 4) {
            v = walk(tokens, v.substring(1)); hops++
        }
        return v
    }
}
