package com.example.sdr.sources

import com.example.sdr.decoders.ftx.maidenheadPoint
import com.example.sdr.receiver.ReceiverSource
import android.util.AtomicFile
import androidx.core.util.writeText
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.net.HttpURLConnection
import com.example.sdr.sources.kiwi.kiwiAddress
import java.net.URI
import java.net.URL
import org.json.JSONObject

internal suspend fun <T> retryDirectoryIo(
    pause: suspend (Long) -> Unit = { delay(it) },
    request: () -> T,
): T {
    for (waitMs in listOf(3_000L, 10_000L)) {
        try {
            return request()
        } catch (_: IOException) {
            pause(waitMs)
        }
    }
    return request()
}

// Called on Dispatchers.IO. Only a successfully parsed directory replaces the previous one.
internal class SdrListStore(file: File, private val legacy: File? = null) {
    private val cache = AtomicFile(file)

    fun cached(): DirectorySnapshot? = runCatching {
        // Both versions store the original SDR List response, including Kiwi entries.
        val source = if (!cache.baseFile.exists() && legacy?.isFile == true) AtomicFile(legacy) else cache
        val json = source.openRead().bufferedReader().use { it.readText() }
        snapshot(json, source.baseFile.lastModified())
    }.getOrNull()

    suspend fun fetch(): DirectorySnapshot {
        val json = retryDirectoryIo(request = ::download)
        currentCoroutineContext().ensureActive()
        return save(json)
    }

    private fun snapshot(json: String, time: Long) = DirectorySnapshot(
        SdrListDirectory.withDefault(SdrListDirectory.parse(json)), time,
    )

    fun save(json: String): DirectorySnapshot {
        val result = snapshot(json, System.currentTimeMillis())
        try {
            cache.writeText(json)
            legacy?.delete()
        } catch (_: IOException) {
            // Storage failure must not hide a valid network result.
        }
        return result
    }

    private fun download(): String {
        val connection = URL("https://sdr.shbrg.nl/api/get_websdrs").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            val status = connection.responseCode
            if (status == 408 || status in 500..599) throw IOException("Directory HTTP $status")
            check(status == 200) { "Directory HTTP $status" }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val result = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    check(result.length + count <= 4_000_000) { "Directory too large" }
                    result.append(buffer, 0, count)
                }
                result.toString()
            }
        } finally { connection.disconnect() }
    }
}

internal object SdrListDirectory {
    // Available before SDR List loads, including when the directory is offline.
    val defaultReceiver = InternetServer(
        "https://sdr-serpuhov.ru/", "Серпуховский WEB SDR", "RUSSIA, Serpuhov",
        37.42725f, 54.91773f, null, emptyList(), ReceiverSource.OPEN_WEB_RX,
    )

    private val defaultAddress = defaultReceiver.url.trimEnd('/')
    private fun isDefault(url: String) = url.trimEnd('/').equals(defaultAddress, ignoreCase = true)

    fun withDefault(receivers: List<InternetServer>): List<InternetServer> = buildList {
        var site = defaultReceiver
        for (receiver in receivers) {
            if (receiver.source == ReceiverSource.OPEN_WEB_RX && isDefault(receiver.url)) site = receiver.copy(url = defaultReceiver.url)
            else add(receiver)
        }
        add(site)
    }

    fun parse(json: String): List<InternetServer> {
        val entries = JSONObject(json).getJSONArray("receivers")
        val result = buildList {
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                if (!entry.optBoolean("is_active")) continue
                val source = when (entry.optString("software").lowercase()) {
                    "openwebrx" -> ReceiverSource.OPEN_WEB_RX
                    "kiwisdr" -> ReceiverSource.KIWI_SDR
                    else -> continue
                }
                val url = entry.optString("url").trim()
                val uri = runCatching { URI(url) }.getOrNull() ?: continue
                if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank() || uri.userInfo != null) continue
                val grid = entry.optString("grid_locator").trim().uppercase()
                val point = maidenheadPoint(grid.take(6))
                if (point == null && source == ReceiverSource.OPEN_WEB_RX) continue
                val name = if (entry.isNull("name")) "" else directoryText(entry.optString("name"))
                val users = entry.optInt("users", -1).takeIf { it >= 0 && entry.optBoolean("users_poll_ok", true) }
                val kiwi = source == ReceiverSource.KIWI_SDR
                val address = if (kiwi) kiwiAddress(url)?.toString() ?: continue else url
                val capacity = entry.optInt("max_users", -1).takeIf { kiwi && it > 0 }
                add(InternetServer(address, name.ifBlank { uri.host }, if (point == null) "" else grid,
                    point?.lon?.toFloat() ?: Float.NaN, point?.lat?.toFloat() ?: Float.NaN,
                    users, emptyList(), source, capacity))
            }
        }.distinctBy { it.key }
        require(result.isNotEmpty()) { "Empty receiver directory" }
        return result
    }
}
