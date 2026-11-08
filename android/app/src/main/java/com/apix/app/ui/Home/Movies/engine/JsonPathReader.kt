package com.apix.app.ui.Home.Movies.engine

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** A deliberately small JSONPath reader: $, dotted keys, [index], [*], and quoted keys. */
object JsonPathReader {
    fun read(json: String, expression: String): List<String> = readValues(json, expression).mapNotNull { value ->
        when (value) {
            null -> null
            is Map<*, *>, is List<*> -> stringify(value)
            else -> value.toString()
        }
    }

    /** Structured counterpart used by V2 loops so `${item.id}` survives JSON extraction. */
    fun readValues(json: String, expression: String): List<Any?> {
        val root = JSONTokener(json).nextValue()
        return read(root, expression).mapNotNull { convert(it) }
    }

    private fun convert(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> {
            val map = linkedMapOf<String, Any?>()
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = convert(value.opt(key))
            }
            map
        }
        is JSONArray -> (0 until value.length()).map { convert(value.opt(it)) }
        is Map<*, *> -> value.entries.associate { it.key.toString() to convert(it.value) }
        is List<*> -> value.map(::convert)
        else -> value
    }

    private fun stringify(value: Any?): String = when (value) {
        is Map<*, *> -> org.json.JSONObject(value.entries.associate { it.key.toString() to it.value }).toString()
        is List<*> -> org.json.JSONArray(value).toString()
        else -> value?.toString().orEmpty()
    }

    fun read(root: Any?, expression: String): List<Any?> {
        val tokens = tokenize(expression)
        var current = listOf(root)
        for (token in tokens) {
            val next = ArrayList<Any?>()
            current.forEach { value ->
                when (value) {
                    is JSONObject -> if (token == "*") {
                        val keys = value.keys()
                        while (keys.hasNext()) next += value.opt(keys.next())
                    } else if (value.has(token)) next += value.opt(token)
                    is JSONArray -> when (token) {
                        "*" -> for (i in 0 until value.length()) next += value.opt(i)
                        else -> token.toIntOrNull()?.let { if (it in 0 until value.length()) next += value.opt(it) }
                    }
                    is List<*> -> if (token == "*") next.addAll(value) else token.toIntOrNull()?.let { value.getOrNull(it)?.let(next::add) }
                    is Map<*, *> -> if (token == "*") next.addAll(value.values) else if (value.containsKey(token)) next += value[token]
                }
            }
            current = next
            if (current.isEmpty()) break
        }
        return current
    }

    private fun tokenize(expression: String): List<String> {
        val path = expression.trim().removePrefix("$").removePrefix(".")
        if (path.isBlank()) return emptyList()
        val result = mutableListOf<String>()
        val token = StringBuilder()
        var index = 0
        while (index < path.length) {
            when (val c = path[index]) {
                '.' -> {
                    if (token.isNotEmpty()) { result += token.toString(); token.setLength(0) }
                    index++
                }
                '[' -> {
                    if (token.isNotEmpty()) { result += token.toString(); token.setLength(0) }
                    val close = path.indexOf(']', index + 1)
                    if (close < 0) throw IllegalArgumentException("Invalid JSONPath: missing ]")
                    val raw = path.substring(index + 1, close).trim().removeSurrounding("'").removeSurrounding("\"")
                    if (raw.isNotEmpty()) result += raw
                    index = close + 1
                    if (index < path.length && path[index] == '.') index++
                }
                else -> { token.append(c); index++ }
            }
        }
        if (token.isNotEmpty()) result += token.toString()
        return result
    }
}
