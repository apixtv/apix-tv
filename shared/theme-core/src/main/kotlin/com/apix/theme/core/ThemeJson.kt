package com.apix.theme.core

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Strict, bounded JSON reading for theme packages.
 * The raw text is pre-scanned (depth, size, node count) before org.json parses it, so a
 * hostile document cannot exhaust the stack or memory. Values are converted to plain
 * Kotlin types: Map<String, Any?>, List<Any?>, String, Double/Long, Boolean, null.
 */
object ThemeJson {
    class Limits(val maxBytes: Int = 512 * 1024, val maxDepth: Int = 48, val maxValues: Int = 60_000)

    class JsonLimitException(message: String) : IllegalArgumentException(message)

    fun parseObject(text: String, limits: Limits = Limits()): Map<String, Any?> {
        preScan(text, limits)
        val v = JSONTokener(text).nextValue()
        if (v !is JSONObject) throw JsonLimitException("Root must be a JSON object")
        return toKotlin(v) as Map<String, Any?>
    }

    private fun preScan(text: String, limits: Limits) {
        if (text.length > limits.maxBytes) throw JsonLimitException("JSON document too large")
        var depth = 0; var values = 0; var inString = false; var escape = false
        for (c in text) {
            if (inString) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> { inString = true; values++ }
                '{', '[' -> { depth++; values++; if (depth > limits.maxDepth) throw JsonLimitException("JSON nesting too deep") }
                '}', ']' -> depth--
                ',' -> values++
            }
            if (values > limits.maxValues) throw JsonLimitException("JSON has too many values")
        }
    }

    private fun toKotlin(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> {
            val m = LinkedHashMap<String, Any?>()
            // org.json keeps the last duplicate silently; a theme must not rely on that.
            for (k in v.keys()) m[k] = toKotlin(v.opt(k))
            m
        }
        is JSONArray -> (0 until v.length()).map { toKotlin(v.opt(it)) }
        is Int -> v.toLong()
        is Long -> v
        is Float -> v.toDouble()
        is Double -> v
        is java.math.BigDecimal -> v.toDouble()
        is java.math.BigInteger -> v.toLong()
        is Number -> v.toDouble()
        is Boolean, is String -> v
        else -> v.toString()
    }

    /** Deterministic serializer (sorted keys) used for catalog/state files. */
    fun write(value: Any?): String = buildString { writeTo(this, value) }

    private fun writeTo(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> sb.append(JSONObject.quote(v))
            is Boolean -> sb.append(v)
            is Number -> sb.append(if (v is Double && v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString())
            is Map<*, *> -> {
                sb.append('{')
                v.entries.sortedBy { it.key.toString() }.forEachIndexed { i, e ->
                    if (i > 0) sb.append(',')
                    sb.append(JSONObject.quote(e.key.toString())).append(':'); writeTo(sb, e.value)
                }
                sb.append('}')
            }
            is Iterable<*> -> { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(','); writeTo(sb, x) }; sb.append(']') }
            else -> sb.append(JSONObject.quote(v.toString()))
        }
    }
}

internal fun Any?.asMap(): Map<String, Any?>? = this as? Map<String, Any?>
internal fun Any?.asList(): List<Any?>? = this as? List<Any?>
internal fun Any?.asStr(): String? = this as? String
internal fun Any?.asNum(): Double? = (this as? Number)?.toDouble()
