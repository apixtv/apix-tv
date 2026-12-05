@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content

import java.io.File
import org.json.JSONObject

/**
 * Desktop stand-in for Android's Context so the movie engines and screens shared with the
 * Android app run unchanged on Windows. Storage lives in %APPDATA%/APiXTV.
 */
open class Context {
    open val applicationContext: Context get() = DesktopApp
    open val filesDir: File get() = DesktopStorage.dir("files")
    open val cacheDir: File get() = DesktopStorage.dir("cache")
    open val packageName: String get() = "com.apix.app"
    open val resources: android.content.res.Resources get() = android.content.res.Resources
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = DesktopPrefs.get(name)
    open fun startActivity(intent: Intent) { DesktopIntents.handler(intent) }
    open fun getString(resId: Int): String = ""
    open fun getSystemService(name: String): Any? = null
    open fun getExternalFilesDir(type: String?): File = filesDir
    open val mainLooper: android.os.Looper get() = android.os.Looper.getMainLooper()

    companion object {
        const val MODE_PRIVATE = 0
        const val NOTIFICATION_SERVICE = "notification"
        const val CONNECTIVITY_SERVICE = "connectivity"
    }
}

open class ContextWrapper(open val baseContext: Context) : Context()

/** The single desktop "application". */
object DesktopApp : Context() {
    override val applicationContext: Context get() = this
}

object DesktopStorage {
    val root: File by lazy {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        File(base, "APiXTV").apply { mkdirs() }
    }
    fun dir(name: String): File = File(root, name).apply { mkdirs() }
}

/** Routes the few Intents the shared code fires (open player, open a link). */
object DesktopIntents {
    @Volatile var handler: (Intent) -> Unit = { intent ->
        val url = intent.data?.toString()
        if (intent.action == Intent.ACTION_VIEW && !url.isNullOrBlank()) {
            runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        }
    }
}

open class Intent() {
    var action: String? = null
    var data: android.net.Uri? = null
    var targetClass: Class<*>? = null
    var flags: Int = 0
    val extras = HashMap<String, Any?>()

    constructor(context: Context?, cls: Class<*>) : this() { targetClass = cls }
    constructor(action: String, data: android.net.Uri? = null) : this() { this.action = action; this.data = data }

    fun putExtra(key: String, value: String?): Intent { extras[key] = value; return this }
    fun putExtra(key: String, value: Boolean): Intent { extras[key] = value; return this }
    fun putExtra(key: String, value: Int): Intent { extras[key] = value; return this }
    fun putExtra(key: String, value: Long): Intent { extras[key] = value; return this }
    fun addFlags(f: Int): Intent { flags = flags or f; return this }
    fun setFlags(f: Int): Intent { flags = f; return this }
    fun setPackage(p: String?): Intent = this
    fun getStringExtra(key: String): String? = extras[key] as? String
    fun getBooleanExtra(key: String, def: Boolean): Boolean = extras[key] as? Boolean ?: def

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_CLEAR_TASK = 0x00008000
        const val FLAG_ACTIVITY_CLEAR_TOP = 0x04000000
        const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000
    }
}

interface SharedPreferences {
    fun getString(key: String, def: String?): String?
    fun getInt(key: String, def: Int): Int
    fun getLong(key: String, def: Long): Long
    fun getBoolean(key: String, def: Boolean): Boolean
    fun getFloat(key: String, def: Float): Float
    fun getStringSet(key: String, def: Set<String>?): Set<String>?
    fun contains(key: String): Boolean
    fun edit(): Editor
    fun getAll(): Map<String, *>


    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun apply()
        fun commit(): Boolean
    }
}

/** JSON-file backed SharedPreferences, one file per name, written atomically. */
object DesktopPrefs {
    private val cache = HashMap<String, FilePrefs>()
    @Synchronized fun get(name: String): SharedPreferences = cache.getOrPut(name) { FilePrefs(name) }

    private class FilePrefs(name: String) : SharedPreferences {
        private val file = File(DesktopStorage.dir("prefs"), name.replace(Regex("[^\\w.-]"), "_") + ".json")
        private val map: MutableMap<String, Any?> = load()

        private fun load(): MutableMap<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            runCatching {
                if (!file.exists()) return@runCatching
                val o = JSONObject(file.readText())
                o.keys().forEach { k ->
                    val entry = o.optJSONObject(k) ?: return@forEach
                    out[k] = when (entry.optString("t")) {
                        "s" -> entry.optString("v")
                        "i" -> entry.optInt("v")
                        "l" -> entry.optLong("v")
                        "b" -> entry.optBoolean("v")
                        "f" -> entry.optDouble("v").toFloat()
                        "set" -> entry.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
                        else -> null
                    }
                }
            }
            return out
        }

        @Synchronized private fun persist() {
            val o = JSONObject()
            map.forEach { (k, v) ->
                val e = JSONObject()
                when (v) {
                    is String -> e.put("t", "s").put("v", v)
                    is Int -> e.put("t", "i").put("v", v)
                    is Long -> e.put("t", "l").put("v", v)
                    is Boolean -> e.put("t", "b").put("v", v)
                    is Float -> e.put("t", "f").put("v", v.toDouble())
                    is Set<*> -> e.put("t", "set").put("v", org.json.JSONArray(v.map { it.toString() }))
                    else -> return@forEach
                }
                o.put(k, e)
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }

        @Synchronized override fun getString(key: String, def: String?) = map[key] as? String ?: def
        @Synchronized override fun getInt(key: String, def: Int) = (map[key] as? Number)?.toInt() ?: def
        @Synchronized override fun getLong(key: String, def: Long) = (map[key] as? Number)?.toLong() ?: def
        @Synchronized override fun getBoolean(key: String, def: Boolean) = map[key] as? Boolean ?: def
        @Synchronized override fun getFloat(key: String, def: Float) = (map[key] as? Number)?.toFloat() ?: def
        @Suppress("UNCHECKED_CAST")
        @Synchronized override fun getStringSet(key: String, def: Set<String>?) = (map[key] as? Set<String>) ?: def
        @Synchronized override fun contains(key: String) = map.containsKey(key)
        @Synchronized override fun getAll(): Map<String, *> = HashMap(map)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = LinkedHashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false
            override fun putString(key: String, value: String?) = apply { if (value == null) removals += key else changes[key] = value }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putStringSet(key: String, value: Set<String>?) = apply { if (value == null) removals += key else changes[key] = HashSet(value) }
            override fun remove(key: String) = apply { removals += key; changes.remove(key) }
            override fun clear() = apply { clearAll = true }
            override fun apply() { commit() }
            override fun commit(): Boolean {
                synchronized(this@FilePrefs) {
                    if (clearAll) map.clear()
                    removals.forEach { map.remove(it) }
                    map.putAll(changes)
                    return runCatching { persist() }.isSuccess
                }
            }
        }
    }
}
