package com.example.sdr.sources.kiwi

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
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
    var entries by mutableStateOf(prefs.getString("kiwi_servers", null).orEmpty()
        .lines().mapNotNull { kiwiAddress(it)?.toString() }.distinct())
        private set
    var selected by mutableStateOf(prefs.getString("kiwi_selected", null)?.takeIf { it in entries })
        private set

    // Passwords stay in process memory and never enter preferences or favorites.
    private val passwords = mutableMapOf<String, String>()

    fun access(url: String) = KiwiAccess(url, prefs.getString("kiwi_id_$url", null).orEmpty(), passwords[url].orEmpty())

    fun setAccess(url: String, callsign: String, password: String) {
        if (password.isEmpty()) passwords.remove(url) else passwords[url] = password
        prefs.edit { putString("kiwi_id_$url", callsign.trim().ifEmpty { null }) }
    }

    fun add(url: String) {
        if (url !in entries) {
            entries = entries + url
            persist()
        }
    }

    fun select(url: String?) {
        selected = url
        prefs.edit { putString("kiwi_selected", url) }
    }

    fun remove(url: String) {
        setAccess(url, "", "")
        entries = entries - url
        if (selected == url) selected = null
        persist()
    }

    private fun persist() = prefs.edit {
        putString("kiwi_servers", entries.joinToString("\n"))
        putString("kiwi_selected", selected)
    }
}
