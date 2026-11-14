package com.apix.app.iptv

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import com.apix.app.ui.Home.Movies.data.ExtractorLinkType
import com.apix.app.ui.Home.Movies.data.newExtractorLink
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.text.Normalizer
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Xtream account credentials. */
data class IptvCreds(val name: String, val host: String, val user: String, val pass: String)

/**
 * Persistent, encrypted IPTV account store shared by the app module and the movies module.
 * Uses EXACTLY the same storage as the existing IptvLoginActivity / IptvCredStore
 * (prefs "iptv_prefs", keys host/username/password, Keystore alias apix_iptv_key_v1,
 * "v1:" + base64(iv|ciphertext)), so accounts saved by either side are shared.
 * "iptv_mode" switches the app between the IPTV server and the original app server.
 */
object IptvAccount {
    private const val PREFS = "iptv_prefs"
    private const val ALIAS = "apix_iptv_key_v1"
    const val MODE_APP = "app"
    const val MODE_IPTV = "iptv"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(ALIAS)) return ks.getKey(ALIAS, null) as SecretKey
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun enc(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return "v1:" + Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun dec(blob: String?): String? = runCatching {
        if (blob.isNullOrEmpty()) return null
        if (!blob.startsWith("v1:")) return blob // legacy plaintext
        val raw = Base64.decode(blob.substring(3), Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun save(ctx: Context, creds: IptvCreds, expiry: Long = 0L) {
        val days = if (expiry > 0) (expiry - System.currentTimeMillis()) / 86_400_000L else -1L
        prefs(ctx).edit()
            .putString("name", creds.name)
            .putString("host", enc(normalizeHost(creds.host)))
            .putString("username", enc(creds.user))
            .putString("password", enc(creds.pass))
            .putBoolean("active", true)
            .putLong("iptv_expiry_ms", expiry)
            .putLong("iptv_expiry_days", days)
            .putString("iptv_mode", MODE_IPTV)
            .commit()
    }

    fun load(ctx: Context): IptvCreds? {
        val p = prefs(ctx)
        if (!p.getBoolean("active", false)) return null
        val host = dec(p.getString("host", null)) ?: return null
        val user = dec(p.getString("username", null)) ?: return null
        val pass = dec(p.getString("password", null)) ?: ""
        return IptvCreds(p.getString("name", "IPTV") ?: "IPTV", normalizeHost(host), user, pass)
    }

    fun expiry(ctx: Context): Long = prefs(ctx).getLong("iptv_expiry_ms", 0L)
    fun mode(ctx: Context): String = prefs(ctx).getString("iptv_mode", MODE_IPTV) ?: MODE_IPTV
    fun setMode(ctx: Context, mode: String) { prefs(ctx).edit().putString("iptv_mode", mode).commit() }
    fun clear(ctx: Context) { prefs(ctx).edit().clear().commit() }

    /** IPTV mode is on AND a readable account exists. */
    @JvmStatic
    fun isActive(ctx: Context): Boolean = runCatching { mode(ctx) == MODE_IPTV && load(ctx) != null }.getOrDefault(false)

    fun normalizeHost(h: String): String {
        var s = h.trim().trimEnd('/')
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        return s.removeSuffix("/player_api.php").removeSuffix("/get.php")
    }
}

/** Minimal Xtream Codes player_api client (HttpURLConnection — no extra dependency). */
object XtreamApi {
    private const val UA = "IPTVSmartersPlayer"

    fun call(c: IptvCreds, action: String? = null, extra: Map<String, String> = emptyMap()): String {
        val sb = StringBuilder("${c.host}/player_api.php?username=")
            .append(URLEncoder.encode(c.user, "UTF-8"))
            .append("&password=").append(URLEncoder.encode(c.pass, "UTF-8"))
        if (action != null) sb.append("&action=").append(action)
        extra.forEach { (k, v) -> sb.append('&').append(k).append('=').append(URLEncoder.encode(v, "UTF-8")) }
        val con = com.apix.app.security.SecureNetwork.open(URL(sb.toString())) as HttpURLConnection
        con.connectTimeout = 12000
        con.readTimeout = 30000
        con.setRequestProperty("User-Agent", UA)
        try {
            val code = con.responseCode
            if (code == 401 || code == 403) throw SecurityException("بيانات الدخول غير صحيحة")
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return con.inputStream.bufferedReader().use { it.readText() }
        } finally { con.disconnect() }
    }

    fun array(c: IptvCreds, action: String, extra: Map<String, String> = emptyMap()): JSONArray =
        runCatching { JSONArray(call(c, action, extra)) }.getOrElse { JSONArray() }

    fun liveUrl(c: IptvCreds, id: String, ext: String) = "${c.host}/live/${c.user}/${c.pass}/$id.$ext"
    fun movieUrl(c: IptvCreds, id: String, ext: String) = "${c.host}/movie/${c.user}/${c.pass}/$id.$ext"
    fun seriesUrl(c: IptvCreds, id: String, ext: String) = "${c.host}/series/${c.user}/${c.pass}/$id.$ext"
}

/**
 * Matches a movies-section item against the IPTV server's VOD / series library by title
 * (+ alt titles) and year, and emits direct playback links. Used instead of extensions
 * whenever IPTV mode is active.
 */
object IptvVodMatcher {
    private var vodCache: Pair<Long, JSONArray>? = null
    private var seriesCache: Pair<Long, JSONArray>? = null
    private const val TTL = 30 * 60 * 1000L

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("^[a-z]{2,3}\\s*[|:\\-]\\s*"), "") // "AR | Title"
        .replace(Regex("\\(\\d{4}\\)|\\[.*?]|\\b(4k|fhd|hd|sd|1080p|720p|multi|vostfr)\\b"), " ")
        .replace(Regex("[^\\p{L}\\p{Nd}]+"), " ").trim()

    private fun score(name: String, titles: List<String>, year: String): Double {
        val n = norm(name)
        var best = 0.0
        for (t in titles.map(::norm).filter { it.isNotBlank() }) {
            val s = when {
                n == t -> 1.0
                n.startsWith(t) || t.startsWith(n) -> 0.85
                n.contains(t) || t.contains(n) -> 0.7
                else -> {
                    val a = n.split(' ').toSet(); val b = t.split(' ').toSet()
                    a.intersect(b).size.toDouble() / maxOf(1, a.union(b).size)
                }
            }
            best = maxOf(best, s)
        }
        if (year.isNotBlank() && name.contains(year)) best += 0.1
        return best
    }

    private fun cached(c: IptvCreds, series: Boolean): JSONArray {
        val now = System.currentTimeMillis()
        val cur = if (series) seriesCache else vodCache
        if (cur != null && now - cur.first < TTL && cur.second.length() > 0) return cur.second
        val arr = XtreamApi.array(c, if (series) "get_series" else "get_vod_streams")
        if (series) seriesCache = now to arr else vodCache = now to arr
        return arr
    }

    suspend fun resolve(
        ctx: Context,
        titles: List<String>,
        year: String,
        isMovie: Boolean,
        season: Int?,
        episode: Int?,
        onLink: (ExtractorLink) -> Unit,
    ): Int {
        val c = IptvAccount.load(ctx) ?: return 0
        val arr = cached(c, !isMovie)
        val ranked = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { it to score(it.optString("name"), titles, year) }
            .filter { it.second >= 0.6 }
            .sortedByDescending { it.second }
            .take(4)
        var count = 0
        for ((o, _) in ranked) {
            if (isMovie) {
                val id = o.optString("stream_id"); if (id.isBlank()) continue
                val ext = o.optString("container_extension").ifBlank { "mp4" }
                onLink(link("${c.name} · ${o.optString("name")}", XtreamApi.movieUrl(c, id, ext), ext))
                count++
            } else {
                val sid = o.optString("series_id"); if (sid.isBlank()) continue
                val info = runCatching { JSONObject(XtreamApi.call(c, "get_series_info", mapOf("series_id" to sid))) }.getOrNull() ?: continue
                val eps = info.optJSONObject("episodes") ?: continue
                val list = eps.optJSONArray((season ?: 1).toString()) ?: continue
                for (i in 0 until list.length()) {
                    val e = list.optJSONObject(i) ?: continue
                    if (episode != null && e.optInt("episode_num") != episode) continue
                    val ext = e.optString("container_extension").ifBlank { "mp4" }
                    onLink(link("${c.name} · ${o.optString("name")} S${season ?: 1}E${e.optInt("episode_num")}",
                        XtreamApi.seriesUrl(c, e.optString("id"), ext), ext))
                    count++
                    break
                }
            }
        }
        return count
    }

    private suspend fun link(name: String, url: String, ext: String): ExtractorLink =
        newExtractorLink("IPTV", name, url, if (ext == "m3u8") ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO) {
            this.headers = mapOf("User-Agent" to "IPTVSmartersPlayer")
        }
}
