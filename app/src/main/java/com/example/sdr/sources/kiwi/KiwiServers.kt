package com.example.sdr.sources.kiwi

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun kiwiAddress(input: String): HttpUrl? {
    val raw = input.trim()
    if (raw.isEmpty() || raw.length > 1024 || raw.any { it.isWhitespace() || it == '\\' }) return null
    val normalized = when (raw.substringBefore("://", "").lowercase()) {
        "ws" -> "http://" + raw.substringAfter("://")
        "wss" -> "https://" + raw.substringAfter("://")
        "" -> "http://$raw"
        else -> raw
    }
    val url = normalized.toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.newBuilder().query(null).fragment(null)
        .encodedPath(url.encodedPath.trimEnd('/') + "/").build()
}

internal class KiwiServers(private val prefs: SharedPreferences) {
    var selected by mutableStateOf(prefs.getString("kiwi_selected", null)?.let { kiwiAddress(it)?.toString() })
        private set
    var selectedName by mutableStateOf(prefs.getString("kiwi_selected_name", null).orEmpty())
        private set

    // Passwords stay in process memory and never enter preferences or favorites.
    private val passwords = ConcurrentHashMap<String, String>()

    fun hasPassword(url: String) = passwords.containsKey(url)

    fun access(url: String) = KiwiAccess(url, prefs.getString("kiwi_id_$url", null).orEmpty(), passwords[url].orEmpty())

    fun setAccess(url: String, callsign: String, password: String) {
        if (password.isEmpty()) passwords.remove(url) else passwords[url] = password
        prefs.edit { putString("kiwi_id_$url", callsign.trim().ifEmpty { null }) }
    }

    fun select(url: String?, name: String = "") {
        selected = url
        selectedName = name
        prefs.edit {
            putString("kiwi_selected", url)
            putString("kiwi_selected_name", name)
        }
    }

    fun remove(url: String) {
        setAccess(url, "", "")
        if (selected == url) select(null)
    }
}
