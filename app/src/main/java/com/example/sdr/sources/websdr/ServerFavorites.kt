package com.example.sdr.sources.websdr

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer

internal class ServerFavorites(context: Context, val source: ReceiverSource) {
    private val preferences = context.getSharedPreferences("server_favorites", Context.MODE_PRIVATE)
    private val key = source.storedValue
    var urls by mutableStateOf(preferences.getStringSet(key, null).orEmpty().mapNotNull { serverAddress(it)?.toString()?.trimEnd('/') }.toSet())
        private set

    fun contains(address: String) = address.trimEnd('/') in urls

    fun toggle(address: String) {
        val url = address.trimEnd('/')
        urls = if (url in urls) urls - url else urls + url
        preferences.edit { putStringSet(key, urls) }
    }
}

internal class ServerGroups(receivers: List<InternetServer>, keys: Set<String>) {
    val favorites: List<InternetServer>
    val ordered: List<InternetServer>

    init {
        if (keys.isEmpty()) {
            favorites = emptyList()
            ordered = receivers
        } else {
            val (pinned, others) = receivers.partition { it.key in keys }
            favorites = pinned
            ordered = pinned + others
        }
    }
}
