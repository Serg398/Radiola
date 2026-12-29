package com.example.sdr.sources

import android.content.Context
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.serverAddress
import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

internal class LocalCatalog(
    val online: List<InternetServer> = emptyList(),
    val hiddenKeys: Set<String> = emptySet(),
    val etag: String? = null,
) {
    fun visiblePersonal(entries: List<InternetServer>) =
        if (hiddenKeys.isEmpty()) entries else entries.filterNot { it.key in hiddenKeys }
}

internal fun readLocalServers(context: Context): LocalCatalog = try {
    context.assets.open("servers.json").bufferedReader().use { reader ->
        parseLocalServers(JSONObject(reader.readText()))
    }
} catch (_: IOException) {
    LocalCatalog()
} catch (_: JSONException) {
    LocalCatalog()
}

internal fun parseLocalServers(snapshot: JSONObject, etag: String? = null): LocalCatalog {
    if (snapshot.getInt("version") != 2) throw JSONException("Unsupported catalog version")
    val rows = snapshot.getJSONArray("servers")
    val hidden = hashSetOf<String>()
    val online = buildList {
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val sources = row.optJSONArray("sources") ?: continue
            if (sources.length() == 0) continue
            val source = when (row.optString("type")) {
                "WebSDR" -> ReceiverSource.WEB_SDR
                "OpenWebRX" -> ReceiverSource.OPEN_WEB_RX
                "KiwiSDR" -> ReceiverSource.KIWI_SDR
                else -> continue
            }
            val address = serverAddress(row.optString("url")) ?: continue
            val blocked = source == ReceiverSource.KIWI_SDR && row.optInt("extApi", -1) == 0
            val status = row.getString("status")
            if (status != "online" && status != "offline") throw JSONException("Invalid server status")
            if (status == "offline" || blocked) {
                hidden.add(serverKey(source, address.toString()))
                continue
            }
            val lat = row.optDouble("lat").toFloat()
            val lon = row.optDouble("lon").toFloat()
            val located = lat in -90f..90f && lon in -180f..180f && (lat != 0f || lon != 0f)
            val ranges = row.optJSONArray("bandsHz")
            val bands = buildList {
                for (i in 0 until (ranges?.length() ?: 0)) {
                    val pair = ranges?.optJSONArray(i) ?: continue
                    val low = pair.optDouble(0)
                    val high = pair.optDouble(1)
                    if (low >= 0 && high > low && high.isFinite()) {
                        add(WebSdrBand(low / 1e6, high / 1e6, row.optString("antenna")))
                    }
                }
            }
            add(InternetServer(address.toString(), row.optString("name").ifBlank { address.host },
                row.optString("location"), if (located) lon else Float.NaN, if (located) lat else Float.NaN,
                row.optInt("users", -1).takeIf { it >= 0 }, bands, source,
                row.optInt("maxUsers", -1).takeIf { it > 0 }))
        }
    }.distinctBy { it.key }
    if (rows.length() > 0 && online.isEmpty() && hidden.isEmpty()) throw JSONException("No valid servers")
    return LocalCatalog(online, hidden, etag)
}
