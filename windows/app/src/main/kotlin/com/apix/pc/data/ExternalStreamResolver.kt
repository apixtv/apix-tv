package com.apix.pc.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/** Resolves protected panel stream links (apix.png) with the external X_DP_K key. */
object ExternalStreamResolver {
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true).build()
    }

    fun isApixPayload(url: String): Boolean {
        val lower = url.trim().lowercase()
        val clean = lower.substringBefore('#').substringBefore('?')
        return clean.endsWith("/apix.png") || clean == "apix.png"
    }

    fun resolve(spec: StreamSpec, title: String, playerType: String): StreamConfig {
        val raw = spec.url?.trim().orEmpty()
        require(isHttpUrl(raw)) { "رابط القناة غير موجود أو غير صالح" }
        val data = if (isApixPayload(raw)) fetchProtected(raw) else JSONObject().put("url", raw)
        val url = data.optString("url").trim()
        require(isHttpUrl(url)) { "ملف apix.png لم يحتوِ رابط بث صالحاً" }

        val headerMap = linkedMapOf<String, String>()
        spec.userAgent?.takeIf(String::isNotBlank)?.let { headerMap["User-Agent"] = it }
        spec.referer?.takeIf(String::isNotBlank)?.let { headerMap["Referer"] = it }
        spec.cookie?.takeIf(String::isNotBlank)?.let { headerMap["Cookie"] = it }
        spec.origin?.takeIf(String::isNotBlank)?.let { headerMap["Origin"] = it }
        spec.customHeaders.orEmpty().forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) headerMap[k] = v }
        listOf("headers", "customHeaders").forEach { key ->
            val obj = data.optJSONObject(key) ?: return@forEach
            obj.keys().forEach { name ->
                val value = obj.optString(name)
                if (name.isNotBlank() && value.isNotBlank()) headerMap[name] = value
            }
        }

        val drm = data.optJSONObject("drm")
        val selectedPlayer = data.optString("player").takeIf(String::isNotBlank) ?: playerType
        return StreamConfig(
            url = url,
            title = data.optString("name").takeIf(String::isNotBlank) ?: title,
            playerType = if (selectedPlayer.lowercase() in setOf("webview", "shaka", "shaka_web", "hybrid")) "shaka_web" else selectedPlayer,
            drmScheme = drm?.optString("scheme")?.takeIf(String::isNotBlank) ?: spec.drmScheme,
            drmKeyId = drm?.optString("keyId")?.takeIf(String::isNotBlank) ?: spec.drmKeyId,
            drmKey = drm?.optString("key")?.takeIf(String::isNotBlank) ?: spec.drmKey,
            drmLicenseUrl = drm?.optString("licenseUrl")?.takeIf(String::isNotBlank) ?: spec.drmLicenseUrl,
            userAgent = headerMap.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value,
            referer = headerMap.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
            customHeaders = headerMap,
            subtitleUrl = data.optString("subtitleUrl").takeIf(String::isNotBlank) ?: spec.subtitleUrl,
            subtitleLanguage = data.optString("subtitleLanguage").takeIf(String::isNotBlank) ?: spec.subtitleLanguage,
        )
    }

    private fun fetchProtected(url: String): JSONObject {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0")
            .header("Accept", "application/json, image/png, */*").get().build()
        val body = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("apix.png HTTP \${response.code}")
            response.body?.string()?.trim().orEmpty()
        }
        require(body.isNotBlank()) { "استجابة apix.png فارغة" }
        val plain = PayloadCipher.decryptExternal(body)
        val obj = JSONObject(plain)
        if (obj.optString("type") == "okru_extractor") {
            throw UnsupportedOperationException("رابط OK.ru المشفر يحتاج إلى مستخرج OK.ru غير متوفر في مشغل Windows الحالي")
        }
        return obj
    }

    private fun isHttpUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)
}
