package com.apix.app.iptv

import android.content.Context
import com.apix.app.data.AndroidStreamConfig
import com.apix.app.data.Category
import com.apix.app.data.Channel
import com.apix.app.data.SideMenu
import com.apix.app.data.SubChannel
import com.lagradost.cloudstream3.apix.iptv.IptvAccount
import com.lagradost.cloudstream3.apix.iptv.IptvCreds
import com.lagradost.cloudstream3.apix.iptv.XtreamApi
import org.json.JSONObject

/**
 * Turns an Xtream account into the app's ORIGINAL data model (Category / Channel / SideMenu),
 * so IPTV uses exactly the same main screen and sub-channel screen — no separate UI.
 *
 *  Main screen: 4 fixed sections (رياضة / أفلام / أخرى / دول).
 *  Each Xtream live category = one "main channel" (actionType open_submenu).
 *  Its streams = SubChannels in a SideMenu → opens the original SubChannels screen.
 */
object IptvManager {

    data class LoginResult(val ok: Boolean, val message: String, val expiry: Long = 0L)
    data class Bundle(val categories: List<Category>, val sideMenus: Map<String, SideMenu>)

    private const val SPORTS = "iptv_sports"
    private const val MOVIES = "iptv_movies"
    private const val OTHER = "iptv_other"
    private const val COUNTRIES = "iptv_countries"

    @Volatile private var cache: Pair<Long, Bundle>? = null
    private const val TTL = 20 * 60 * 1000L

    fun isActive(ctx: Context) = IptvAccount.isActive(ctx)

    /** Validates against player_api.php and saves (encrypted) on success. Call off the main thread. */
    fun login(ctx: Context, name: String, host: String, user: String, pass: String): LoginResult {
        val creds = IptvCreds(name.ifBlank { "IPTV" }, IptvAccount.normalizeHost(host), user.trim(), pass.trim())
        return try {
            val info = JSONObject(XtreamApi.call(creds)).optJSONObject("user_info")
                ?: return LoginResult(false, "استجابة غير صالحة من السيرفر")
            if (info.optInt("auth", 0) != 1) return LoginResult(false, "بيانات الدخول غير صحيحة")
            val status = info.optString("status")
            if (status.isNotBlank() && !status.equals("Active", true)) return LoginResult(false, "الحساب غير فعال ($status)")
            val exp = info.optString("exp_date").toLongOrNull()?.times(1000) ?: 0L
            val max = info.optString("max_connections").toIntOrNull()
            val active = info.optString("active_cons").toIntOrNull()
            if (max != null && max > 0 && active != null && active >= max) {
                return LoginResult(false, "تم بلوغ الحد الأقصى للاتصالات ($active/$max)")
            }
            IptvAccount.save(ctx, creds, exp)
            cache = null
            val days = if (exp > 0) (exp - System.currentTimeMillis()) / 86_400_000L else -1
            LoginResult(true, if (days in 0..6) "تم التفعيل — ينتهي الاشتراك خلال $days أيام" else "تم تفعيل حساب IPTV", exp)
        } catch (e: SecurityException) {
            LoginResult(false, e.message ?: "بيانات الدخول غير صحيحة")
        } catch (e: Exception) {
            LoginResult(false, "تعذر الاتصال بالسيرفر")
        }
    }

    fun logout(ctx: Context) { IptvAccount.clear(ctx); cache = null }

    fun classify(name: String): String {
        val n = name.lowercase()
        val sports = listOf("sport", "رياض", "bein", "ssc", "espn", "dazn", "football", "soccer", "كرة", "ad sport", "alkass", "الكاس", "nba", "ufc", "wwe", "f1")
        val movies = listOf("movie", "cinema", "film", "افلام", "أفلام", "سينما", "osn", "mbc max", "rotana cinema", "box office", "hbo", "series", "مسلسل")
        val countries = listOf("arab", "عرب", "iraq", "عراق", "saudi", "سعود", "egypt", "مصر", "kuwait", "كويت", "uae", "امارات", "qatar", "قطر",
            "syria", "سوري", "leban", "لبنان", "jordan", "اردن", "morocco", "مغرب", "algeria", "جزائر", "tunis", "تونس", "oman", "عمان", "bahrain", "بحرين",
            "yemen", "يمن", "libya", "ليبيا", "sudan", "سودان", "palest", "فلسطين", "turk", "ترك", "iran", "ايران", "kurd", "كرد", "france", "germany",
            "italy", "spain", "uk", "usa", "canada", "india", "pakistan", "africa", "europe", "asia", "latino", "brazil")
        return when {
            sports.any { n.contains(it) } -> SPORTS
            movies.any { n.contains(it) } -> MOVIES
            Regex("^\\s*[a-z]{2,3}\\s*[|:\\-]").containsMatchIn(n) || countries.any { Regex("(^|[^a-z])${Regex.escape(it)}").containsMatchIn(n) } -> COUNTRIES
            else -> OTHER
        }
    }

    /** Builds the IPTV data in the original model. Network call — use from Dispatchers.IO. */
    fun load(ctx: Context, force: Boolean = false): Bundle? {
        cache?.let { if (!force && System.currentTimeMillis() - it.first < TTL) return it.second }
        val c = IptvAccount.load(ctx) ?: return null
        val cats = XtreamApi.array(c, "get_live_categories")
        val streams = XtreamApi.array(c, "get_live_streams")
        val ext = ctx.getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE).getString("iptv_link_format", "m3u8") ?: "m3u8"

        // streams grouped by category id
        val byCat = HashMap<String, MutableList<JSONObject>>()
        for (i in 0 until streams.length()) {
            val s = streams.optJSONObject(i) ?: continue
            byCat.getOrPut(s.optString("category_id")) { mutableListOf() }.add(s)
        }

        val sideMenus = LinkedHashMap<String, SideMenu>()
        val buckets = linkedMapOf(SPORTS to LinkedHashMap<String, Channel>(), MOVIES to LinkedHashMap(),
            OTHER to LinkedHashMap(), COUNTRIES to LinkedHashMap())

        for (i in 0 until cats.length()) {
            val cat = cats.optJSONObject(i) ?: continue
            val cid = cat.optString("category_id")
            val list = byCat[cid].orEmpty()
            if (list.isEmpty()) continue
            val cname = cat.optString("category_name").trim()
            val menuId = "iptv_menu_$cid"
            val subs = LinkedHashMap<String, SubChannel>()
            list.forEachIndexed { idx, s ->
                val sid = s.optString("stream_id")
                subs["iptv_$sid"] = SubChannel(
                    id = "iptv_$sid", name = s.optString("name").trim(),
                    imageUrl = s.optString("stream_icon"), sortOrder = s.optInt("num", idx),
                    androidActionType = "native",
                    androidStream = AndroidStreamConfig(
                        url = XtreamApi.liveUrl(c, sid, ext),
                        headers = mapOf("userAgent" to "IPTVSmartersPlayer")
                    )
                )
            }
            sideMenus[menuId] = SideMenu(id = menuId, name = cname, channels = subs)
            // Category logo = first channel logo that exists on the server.
            val logo = list.firstOrNull { it.optString("stream_icon").startsWith("http") }?.optString("stream_icon") ?: ""
            buckets.getValue(classify(cname))["iptv_cat_$cid"] = Channel(
                id = "iptv_cat_$cid", name = cname, imageUrl = logo, sortOrder = i,
                actionType = "open_submenu", sideMenuId = menuId
            )
        }

        val titles = mapOf(SPORTS to "رياضة", MOVIES to "أفلام", OTHER to "أخرى", COUNTRIES to "دول")
        val categories = buckets.entries.mapIndexed { idx, (id, chans) ->
            Category(id = id, name = titles.getValue(id), sortOrder = idx, channels = chans)
        }.filter { !it.channels.isNullOrEmpty() }

        return Bundle(categories, sideMenus).also { cache = System.currentTimeMillis() to it }
    }
}
