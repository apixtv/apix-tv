package com.apix.theme.core

/**
 * Data access used by bindings and conditions. Paths are dotted identifiers
 * (`player.title`, `item.poster`). Only values the host registered are reachable;
 * there is no reflection, method call or expression evaluation.
 */
fun interface ThemeDataScope {
    fun get(path: String): Any?
}

/** Child scope for repeat: `alias.*` resolves inside the item, everything else falls back. */
class ItemScope(private val parent: ThemeDataScope, private val alias: String, private val item: Any?, private val index: Int) : ThemeDataScope {
    override fun get(path: String): Any? {
        if (path == alias) return item
        if (path == "$alias.index") return index
        if (path.startsWith("$alias.")) return ThemeBinding.walk(item, path.substring(alias.length + 1))
        return parent.get(path)
    }
}

object ThemeConditions {
    val KEYS = setOf("exists", "truthy", "eq", "neq", "gt", "lt", "capability", "action", "formFactor", "orientation",
        "minWidth", "maxWidth", "minHeight", "dir", "platform", "reducedMotion", "lowPerformance", "not", "all", "any")

    /** Structural validation (no data needed). Returns error message or null. */
    fun check(c: Any?, depth: Int = 0): String? {
        val m = c.asMap() ?: return "condition must be an object"
        if (depth > 8) return "condition nesting too deep"
        if (m.size != 1) return "condition must have exactly one operator"
        val (k, v) = m.entries.first()
        if (k !in KEYS) return "unknown condition operator '$k'"
        return when (k) {
            "not" -> check(v, depth + 1)
            "all", "any" -> (v.asList() ?: return "'$k' needs a list").firstNotNullOfOrNull { check(it, depth + 1) }
            "exists", "truthy", "capability", "action", "orientation", "dir", "platform" ->
                if (v is String && (k !in setOf("exists", "truthy") || ThemeBinding.isPath(v))) null else "'$k' needs a valid string"
            "eq", "neq", "gt", "lt" -> { val l = v.asList(); if (l?.size == 2 && l[0] is String && ThemeBinding.isPath(l[0] as String)) null else "'$k' needs [path, value]" }
            "formFactor" -> if (v is String || v.asList()?.all { it is String } == true) null else "formFactor needs string or list"
            "minWidth", "maxWidth", "minHeight" -> if (v is Number) null else "'$k' needs a number"
            "reducedMotion", "lowPerformance" -> if (v is Boolean) null else "'$k' needs a boolean"
            else -> null
        }
    }

    fun eval(c: Map<String, Any?>?, env: ThemeEnvironment, data: ThemeDataScope, actionAvailable: (String) -> Boolean): Boolean {
        if (c == null) return true
        val (k, v) = c.entries.firstOrNull() ?: return true
        return when (k) {
            "not" -> !eval(v.asMap(), env, data, actionAvailable)
            "all" -> v.asList().orEmpty().all { eval(it.asMap(), env, data, actionAvailable) }
            "any" -> v.asList().orEmpty().any { eval(it.asMap(), env, data, actionAvailable) }
            "exists" -> data.get(v as String).let { it != null && !(it is String && it.isEmpty()) && !(it is Collection<*> && it.isEmpty()) }
            "truthy" -> truthy(data.get(v as String))
            "eq" -> v.asList()!!.let { loose(data.get(it[0] as String)) == loose(it[1]) }
            "neq" -> v.asList()!!.let { loose(data.get(it[0] as String)) != loose(it[1]) }
            "gt" -> v.asList()!!.let { (data.get(it[0] as String).asNum() ?: return false) > (it[1].asNum() ?: return false) }
            "lt" -> v.asList()!!.let { (data.get(it[0] as String).asNum() ?: return false) < (it[1].asNum() ?: return false) }
            "capability" -> v in env.capabilities
            "action" -> actionAvailable(v as String)
            "formFactor" -> if (v is String) env.formFactor == v else env.formFactor in v.asList().orEmpty()
            "orientation" -> env.orientation == v
            "minWidth" -> env.widthDp >= (v.asNum() ?: 0.0)
            "maxWidth" -> env.widthDp <= (v.asNum() ?: 0.0)
            "minHeight" -> env.heightDp >= (v.asNum() ?: 0.0)
            "dir" -> (if (env.rtl) "rtl" else "ltr") == v
            "platform" -> env.platform.id == v
            "reducedMotion" -> env.reducedMotion == v
            "lowPerformance" -> env.lowPerformance == v
            else -> false
        }
    }

    fun truthy(x: Any?): Boolean = when (x) {
        null -> false
        is Boolean -> x
        is Number -> x.toDouble() != 0.0
        is String -> x.isNotEmpty()
        is Collection<*> -> x.isNotEmpty()
        is Map<*, *> -> x.isNotEmpty()
        else -> true
    }

    private fun loose(x: Any?): Any? = when (x) { is Number -> x.toDouble(); else -> x }
}
