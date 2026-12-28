package com.example.sdr.sources.websdr

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.sdr.sources.serverKey
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer

internal class ServerFavorites(context: Context, val source: ReceiverSource) {
    private val preferences = context.serverFavorites()
    private val key = source.storedValue
    var urls by mutableStateOf(preferences.getStringSet(key, null).orEmpty().mapNotNull { serverAddress(it)?.toString()?.trimEnd('/') }.toSet())
        private set

    fun contains(address: String) = address.trimEnd('/') in urls

    fun toggle(address: String) {
        val url = address.trimEnd('/')
        urls = if (url in urls) urls - url else urls + url
        preferences.edit {
            putStringSet(key, urls)
            if (url !in urls) remove(bandKey(source, url))
        }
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

private fun Context.serverFavorites() = getSharedPreferences("server_favorites", Context.MODE_PRIVATE)
private fun bandKey(source: ReceiverSource, url: String) = "band:" + serverKey(source, url)

internal fun Context.isFavoriteServer(source: ReceiverSource, url: String): Boolean =
    url.trimEnd('/') in serverFavorites().getStringSet(source.storedValue, null).orEmpty()

internal class FavoriteBands(private val context: Context, private val source: ReceiverSource) {
    private val prefs = context.serverFavorites()
    private val handler = Handler(Looper.getMainLooper())
    private val pending = AtomicReference<Runnable?>()
    private var address = ""
    private var confirmed: String? = null

    private fun starred() = context.isFavoriteServer(source, address)

    fun begin(url: String): String? {
        address = url.trimEnd('/')
        return if (starred()) prefs.getString(bandKey(source, address), null) else null
    }

    fun expect(id: String) {
        val url = address
        pending.set(Runnable {
            if (url == address) {
                confirmed = id
                save()
            }
        })
    }

    // Only the first audio packet after a band change posts work to the main thread.
    fun onAudio() {
        if (pending.get() != null) pending.getAndSet(null)?.let { handler.post(it) }
    }

    private fun save() {
        val id = confirmed ?: return
        if (!starred()) return
        val key = bandKey(source, address)
        if (prefs.getString(key, null) != id) prefs.edit { putString(key, id) }
    }

    fun end() {
        pending.set(null)
        handler.removeCallbacksAndMessages(null)
        save() // The user may have added the heart during playback.
        confirmed = null
        address = ""
    }
}
