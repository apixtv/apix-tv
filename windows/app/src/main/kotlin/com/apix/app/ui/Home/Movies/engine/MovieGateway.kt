package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import com.apix.app.BuildConfig
import com.apix.app.Net
import com.apix.app.PayloadCipher
import com.apix.app.security.DeviceIntegrity
import com.google.gson.Gson
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** All application config and VIP data cross the configured Worker, never a cloud fallback. */
class MovieGateway(private val context: Context) {
    private val prefs = context.getSharedPreferences("movies_config_cache", Context.MODE_PRIVATE)
    private val gson = Gson()
    fun config(): MoviesConfig = runCatching {
        gson.fromJson(prefs.getString("config", "{}"), MoviesConfig::class.java) ?: MoviesConfig()
    }.getOrDefault(MoviesConfig())

    fun refreshConfig(): MoviesConfig {
        val value = post(JSONObject().put("action", "config"))
        val json = value.getJSONObject("config").toString()
        val config = gson.fromJson(json, MoviesConfig::class.java)
        prefs.edit().putString("config", json).putLong("config_at", System.currentTimeMillis()).apply()
        return config
    }

    /** Panel switches (subtitle engines, servers) must apply without waiting for the daily catalog refresh. */
    fun refreshConfigIfStale(maxAgeMs: Long = 60_000L): MoviesConfig {
        val age = System.currentTimeMillis() - prefs.getLong("config_at", 0L)
        if (age in 0 until maxAgeMs) return config()
        return runCatching { refreshConfig() }.getOrElse { config() }
    }

    fun post(body: JSONObject, accountCode: String? = null, readTimeoutMs: Int = 20_000): JSONObject {
        val worker = BuildConfig.WORKER_URL.trimEnd('/')
        require(worker.startsWith("https://")) { "بوابة الأفلام غير مهيأة" }
        val gate = context.getSharedPreferences("gate_prefs", Context.MODE_PRIVATE)
        val currentCode = gate.getString("bypass_code_used", "").orEmpty().trim().lowercase(java.util.Locale.ROOT)
        if (accountCode != null) check(currentCode == accountCode) { "تم تغيير حساب VIP؛ أعد المحاولة" }
        body.put("code", accountCode ?: currentCode)
        body.put("device_id", DeviceIntegrity.deviceId(context))
        val connection = com.apix.app.security.SecureNetwork.open(URL("$worker/functions/v1/movie-gateway")) as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 12_000
            connection.readTimeout = readTimeoutMs
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-device-id", DeviceIntegrity.deviceId(context))
            Net.verifyPins(connection)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val error = runCatching { JSONObject(connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()).optString("error") }.getOrDefault("")
                val message = when (error) {
                    "account_required" -> "فعّل حساب VIP بكود الاشتراك لحفظ المفضلة"
                    "unauthorized" -> "حساب VIP أو الجهاز غير معتمد؛ تحقق من الاشتراك"
                    else -> "تعذرت مزامنة الأفلام مع السيرفر ($status)"
                }
                throw java.io.IOException(message)
            }
            val raw = connection.inputStream.bufferedReader().use { it.readText() }
            val envelope = JSONObject(raw)
            return if (envelope.has("iv") && envelope.has("data")) JSONObject(PayloadCipher.decryptEnvelope(raw)) else envelope
        } finally { connection.disconnect() }
    }
}
