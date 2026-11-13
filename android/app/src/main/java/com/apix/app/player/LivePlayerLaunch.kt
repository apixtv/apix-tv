package com.apix.app.player

import android.content.Context
import android.content.Intent
import com.apix.app.PlayerActivity
import com.apix.app.data.PlayerConfig
import com.google.gson.Gson
import org.json.JSONObject

object LivePlayerLaunch {
    fun launch(context: Context, config: PlayerConfig) {
        val json = JSONObject(Gson().toJson(config)).apply {
            put("isVod", !config.isLive)
            config.subtitles?.let { tracks ->
                val rows = org.json.JSONArray()
                tracks.forEach { track -> rows.put(JSONObject(Gson().toJson(track)).put("name", track.label)) }
                put("subtitleTracks", rows)
            }
        }
        context.startActivity(Intent(context, PlayerActivity::class.java)
            .putExtra("streamConfig", json.toString()).putExtra("moviePlayback", false))
    }
}
