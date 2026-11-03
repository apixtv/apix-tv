package com.apix.app.iptv

import com.apix.app.data.AndroidStreamConfig
import com.apix.app.data.Category
import com.apix.app.data.Channel
import com.apix.app.data.CustomHeader
import java.security.MessageDigest

data class M3uPlaylist(val key: String, val title: String, val items: List<M3uItem>)

object M3uLiveSource {
    fun identity(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    fun categories(playlist: M3uPlaylist): List<Category> = playlist.items.groupBy { it.group }.entries.mapIndexed { index, entry ->
        val categoryId = "m3u:${playlist.key}:${identity(entry.key)}"
        val channels = entry.value.mapIndexed { position, item ->
            val channelId = "m3u:${playlist.key}:${identity((item.id ?: "") + "|" + item.url + "|" + item.name)}"
            Channel(id = channelId, name = item.name, imageUrl = item.logo.orEmpty(), sortOrder = position,
                androidActionType = "native", androidStream = AndroidStreamConfig(url = item.url,
                    headers = item.headers,
                    customHeaders = item.headers.map { CustomHeader(it.key, it.value) }))
        }.associateBy { it.id }
        Category(id = categoryId, name = entry.key, sortOrder = index, channels = channels)
    }
}