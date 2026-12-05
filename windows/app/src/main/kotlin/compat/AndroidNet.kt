@file:Suppress("unused")
package android.net

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Minimal android.net.Uri on top of java.net.URI (parse, parts, query, builder). */
class Uri private constructor(private val raw: String) {
    private val uri: URI? = runCatching { URI(raw) }.getOrNull()
        ?: runCatching { URI(raw.replace(" ", "%20").replace("|", "%7C")) }.getOrNull()

    val scheme: String? get() = uri?.scheme
    val host: String? get() = uri?.host
    val port: Int get() = uri?.port ?: -1
    val path: String? get() = uri?.path
    val encodedPath: String? get() = uri?.rawPath
    val query: String? get() = uri?.query
    val encodedQuery: String? get() = uri?.rawQuery
    val fragment: String? get() = uri?.fragment
    val authority: String? get() = uri?.authority
    val lastPathSegment: String? get() = pathSegments.lastOrNull()
    val pathSegments: List<String> get() = path.orEmpty().split('/').filter { it.isNotEmpty() }
    val queryParameterNames: Set<String> get() = params().map { it.first }.toCollection(LinkedHashSet())

    private fun params(): List<Pair<String, String>> = encodedQuery.orEmpty().split('&').filter { it.isNotEmpty() }.map {
        val k = it.substringBefore('='); val v = if (it.contains('=')) it.substringAfter('=') else ""
        dec(k) to dec(v)
    }
    private fun dec(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    fun getQueryParameter(key: String): String? = params().firstOrNull { it.first == key }?.second
    fun getQueryParameters(key: String): List<String> = params().filter { it.first == key }.map { it.second }
    fun buildUpon(): Builder = Builder(raw)
    override fun toString(): String = raw
    override fun equals(other: Any?) = other is Uri && other.raw == raw
    override fun hashCode() = raw.hashCode()

    class Builder(base: String = "") {
        private var scheme: String? = null
        private var authority: String? = null
        private var path: String = ""
        private val query = mutableListOf<Pair<String, String>>()
        private var fragment: String? = null
        init {
            if (base.isNotEmpty()) runCatching {
                val u = URI(base)
                scheme = u.scheme; authority = u.rawAuthority; path = u.rawPath.orEmpty(); fragment = u.rawFragment
                u.rawQuery?.split('&')?.filter { it.isNotEmpty() }?.forEach {
                    query += URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
                }
            }
        }
        fun scheme(s: String) = apply { scheme = s }
        fun authority(a: String) = apply { authority = a }
        fun encodedAuthority(a: String) = apply { authority = a }
        fun path(p: String) = apply { path = p.split('/').joinToString("/") { enc(it) } }
        fun encodedPath(p: String) = apply { path = p }
        fun appendPath(p: String) = apply { path = path.trimEnd('/') + "/" + enc(p) }
        fun appendEncodedPath(p: String) = apply { path = path.trimEnd('/') + "/" + p.trimStart('/') }
        fun appendQueryParameter(k: String, v: String?) = apply { query += k to v.orEmpty() }
        fun clearQuery() = apply { query.clear() }
        fun fragment(f: String?) = apply { fragment = f }
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        fun build(): Uri = Uri(buildString {
            scheme?.let { append(it).append("://") }
            authority?.let { append(it) }
            append(path)
            if (query.isNotEmpty()) append('?').append(query.joinToString("&") { enc(it.first) + "=" + enc(it.second) })
            fragment?.let { append('#').append(it) }
        })
        override fun toString() = build().toString()
    }

    companion object {
        @JvmField val EMPTY = Uri("")
        @JvmStatic fun parse(s: String?): Uri = Uri(s.orEmpty())
        @JvmStatic fun fromFile(f: java.io.File): Uri = Uri(f.toURI().toString())
        @JvmStatic fun encode(s: String?): String = URLEncoder.encode(s.orEmpty(), "UTF-8").replace("+", "%20")
        @JvmStatic fun encode(s: String?, allow: String?): String {
            var out = encode(s)
            allow?.forEach { c -> out = out.replace(URLEncoder.encode(c.toString(), "UTF-8"), c.toString()) }
            return out
        }
        @JvmStatic fun decode(s: String?): String = runCatching { URLDecoder.decode(s.orEmpty(), "UTF-8") }.getOrDefault(s.orEmpty())
    }
}
