package com.example.sdr.sources.websdr

import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.kiwi.kiwiAddress
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.example.sdr.receiver.ReceiverSource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

internal fun serverAddress(input: String): HttpUrl? {
    val text = input.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    val address = (if ("://" in text) text else "http://$text").toHttpUrlOrNull() ?: return null
    if (address.username.isNotEmpty() || address.password.isNotEmpty()) return null
    return address.newBuilder().fragment(null).query(null).build()
}

internal class PersonalServers(context: Context) {
    private val prefs = context.getSharedPreferences("personal_servers", Context.MODE_PRIVATE)
    var entries by mutableStateOf(read())
        private set

    init {
        val legacy = context.getSharedPreferences("websdr", Context.MODE_PRIVATE)
        legacy.getString("kiwi_servers", null)?.let { urls ->
            val imported = urls.lines().mapNotNull { line ->
                val url = kiwiAddress(line) ?: return@mapNotNull null
                InternetServer(url.toString(), url.host, "", Float.NaN, Float.NaN, null, emptyList(), ReceiverSource.KIWI_SDR)
            }
            save((entries + imported).distinctBy { it.key })
            legacy.edit { remove("kiwi_servers") }
        }
    }

    private fun read(): List<InternetServer> {
        val rows = runCatching { JSONArray(prefs.getString("entries", "[]")) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val source = ReceiverSource.fromStored(row.optString("source"))
                val address = serverAddress(row.optString("url")) ?: continue
                if (source.online) add(InternetServer(address.toString(), row.optString("name").ifBlank { address.host },
                    "", Float.NaN, Float.NaN, null, emptyList(), source))
            }
        }.distinctBy { it.key }
    }

    fun save(updated: List<InternetServer>) {
        val rows = JSONArray()
        updated.forEach { server ->
            rows.put(JSONObject().put("url", server.url).put("name", server.name).put("source", server.source.storedValue))
        }
        prefs.edit { putString("entries", rows.toString()) }
        entries = updated
    }
}
