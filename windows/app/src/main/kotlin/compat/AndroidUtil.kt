@file:Suppress("unused", "UNUSED_PARAMETER")
package android.util

object Log {
    private val debug = System.getenv("APIX_DEBUG") == "1"
    @JvmStatic fun d(tag: String?, msg: String?): Int { if (debug) println("D/$tag: $msg"); return 0 }
    @JvmStatic fun d(tag: String?, msg: String?, t: Throwable?): Int = d(tag, "$msg ${t?.message}")
    @JvmStatic fun i(tag: String?, msg: String?): Int { if (debug) println("I/$tag: $msg"); return 0 }
    @JvmStatic fun v(tag: String?, msg: String?): Int = 0
    @JvmStatic fun w(tag: String?, msg: String?): Int { println("W/$tag: $msg"); return 0 }
    @JvmStatic fun w(tag: String?, msg: String?, t: Throwable?): Int { println("W/$tag: $msg ${t?.message}"); return 0 }
    @JvmStatic fun w(tag: String?, t: Throwable?): Int { println("W/$tag: ${t?.message}"); return 0 }
    @JvmStatic fun e(tag: String?, msg: String?): Int { System.err.println("E/$tag: $msg"); return 0 }
    @JvmStatic fun e(tag: String?, msg: String?, t: Throwable?): Int { System.err.println("E/$tag: $msg ${t?.message}"); return 0 }
}

class DisplayMetrics { var density = 1f; var widthPixels = 1280; var heightPixels = 800 }

open class LruCache<K : Any, V : Any>(private val maxSize: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > maxSize
    }
    @Synchronized fun get(key: K): V? = map[key]
    @Synchronized fun put(key: K, value: V): V? = map.put(key, value)
    @Synchronized fun remove(key: K): V? = map.remove(key)
    @Synchronized fun evictAll() = map.clear()
    @Synchronized fun size(): Int = map.size
    @Synchronized fun snapshot(): Map<K, V> = LinkedHashMap(map)
}

object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8
    @JvmStatic fun decode(str: String?, flags: Int): ByteArray {
        val s = str.orEmpty().replace(Regex("\\s"), "")
        val norm = if (flags and URL_SAFE != 0 || s.contains('-') || s.contains('_')) s.replace('-', '+').replace('_', '/') else s
        val padded = norm + "=".repeat((4 - norm.length % 4) % 4)
        return java.util.Base64.getDecoder().decode(padded)
    }
    @JvmStatic fun decode(bytes: ByteArray, flags: Int): ByteArray = decode(String(bytes), flags)
    @JvmStatic fun encodeToString(input: ByteArray, flags: Int): String {
        var enc = if (flags and URL_SAFE != 0) java.util.Base64.getUrlEncoder() else java.util.Base64.getEncoder()
        if (flags and NO_PADDING != 0) enc = enc.withoutPadding()
        return enc.encodeToString(input)
    }
    @JvmStatic fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray()
}
