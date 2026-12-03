package com.apix.pc.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class IptvLoginInfo(
    val host: String, val username: String, val password: String, val displayName: String,
    val format: String, val expiry: String?, val maxConnections: Int, val activeConnections: Int
)
data class IptvCategory(val id: String, val name: String, val isSports: Boolean)
data class IptvChannel(val id: String, val name: String, val icon: String, val categoryId: String)

class IptvXtreamClient {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).followRedirects(true).build()

    fun validate(host: String, username: String, password: String, displayName: String, format: String): IptvLoginInfo {
        val normalized = normalizeHost(host)
        val root = request(normalized, username.trim(), password, null) as JSONObject
        val info = root.optJSONObject("user_info") ?: root
        val auth = info.optInt("auth", if (info.optString("auth") == "1") 1 else 0)
        require(auth == 1 && info.optString("status").lowercase() !in setOf("disabled", "banned")) {
            "بيانات دخول سيرفر IPTV غير صحيحة أو الاشتراك معطّل"
        }
        val expiry = info.optString("exp_date").takeIf { it.isNotBlank() && it != "null" && it != "0" }
        return IptvLoginInfo(normalized, username.trim(), password, displayName.ifBlank { "IPTV" },
            if (format.equals("ts", true)) "ts" else "m3u8", expiry,
            info.optInt("max_connections", 0), info.optInt("active_cons", 0))
    }

    fun categories(account: IptvLoginInfo): List<IptvCategory> {
        val arr = request(account.host, account.username, account.password, "get_live_categories") as JSONArray
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = row.optString("category_name").trim()
            if (name.isBlank()) return@mapNotNull null
            IptvCategory(row.optString("category_id"), name, isSports(name))
        }.sortedWith(compareByDescending<IptvCategory> { it.isSports }.thenBy { it.name.lowercase() })
    }

    fun channels(account: IptvLoginInfo, categoryId: String? = null): List<IptvChannel> {
        val extra = if (categoryId.isNullOrBlank()) emptyMap() else mapOf("category_id" to categoryId)
        val arr = request(account.host, account.username, account.password, "get_live_streams", extra) as JSONArray
        return (0 until arr.length()).mapNotNull { i ->
            val row = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = row.optString("stream_id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            IptvChannel(id, row.optString("name").ifBlank { "قناة" }, row.optString("stream_icon"), row.optString("category_id"))
        }
    }

    fun stream(account: IptvLoginInfo, channel: IptvChannel): StreamConfig {
        val url = "\${account.host}/live/\${enc(account.username)}/\${enc(account.password)}/\${enc(channel.id)}.\${account.format}"
        return StreamConfig(url, channel.name, "shaka_web", null, null, null, null,
            "IPTVSmartersPlayer", null, emptyMap())
    }

    private fun request(host: String, username: String, password: String, action: String?, extra: Map<String, String> = emptyMap()): Any {
        val base = "\$host/player_api.php".toHttpUrlOrNull() ?: error("رابط السيرفر غير صالح")
        val builder = base.newBuilder().addQueryParameter("username", username).addQueryParameter("password", password)
        action?.let { builder.addQueryParameter("action", it) }
        extra.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val req = Request.Builder().url(builder.build()).header("User-Agent", "IPTVSmartersPlayer").get().build()
        val body = http.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("IPTV HTTP \${response.code}")
            response.body?.string().orEmpty()
        }
        return if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body)
    }

    private fun normalizeHost(raw: String): String {
        var value = raw.trim()
        if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) value = "http://$value"
        value = value.trimEnd('/')
        val url = value.toHttpUrlOrNull() ?: error("رابط السيرفر غير صالح")
        require(url.scheme in setOf("http", "https") && (url.encodedPath.isBlank() || url.encodedPath == "/")) {
            "أدخل عنوان السيرفر فقط دون مسار player_api.php"
        }
        return url.toString().trimEnd('/')
    }

    private fun isSports(name: String): Boolean {
        val n = name.lowercase()
        return listOf("sport", "bein", "ssc", "ad sport", "football", "dazn", "espn", "alkass", "رياض", "كرة", "الكأس").any(n::contains)
    }
    private fun enc(value: String) = java.net.URLEncoder.encode(value, Charsets.UTF_8.name())
}
