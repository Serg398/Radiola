package com.example.sdr.sources.openwebrx

import com.example.sdr.decoders.ftx.maidenheadPoint
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.DirectorySnapshot
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.directoryText
import android.util.AtomicFile
import androidx.core.util.writeText
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.net.HttpURLConnection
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
internal class OpenWebRxStore(file: File) {
    private val cache = AtomicFile(file)

    fun cached(): DirectorySnapshot? = runCatching {
        val json = cache.openRead().bufferedReader().use { it.readText() }
        snapshot(json, cache.baseFile.lastModified())
    }.getOrNull()

    suspend fun fetch(): DirectorySnapshot {
        val json = retryDirectoryIo(request = ::download)
        currentCoroutineContext().ensureActive()
        return save(json)
    }

    private fun snapshot(json: String, time: Long) = DirectorySnapshot(
        OpenWebRxDirectory.withDefault(OpenWebRxDirectory.parse(json)), time,
    )

    fun save(json: String): DirectorySnapshot {
        val result = snapshot(json, System.currentTimeMillis())
        try {
            cache.writeText(json)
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

internal object OpenWebRxDirectory {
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
            if (isDefault(receiver.url)) site = receiver.copy(url = defaultReceiver.url)
            else add(receiver)
        }
        add(site)
    }

    fun parse(json: String): List<InternetServer> {
        val entries = JSONObject(json).getJSONArray("receivers")
        val result = buildList {
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                if (!entry.optString("software").equals("OpenWebRX", ignoreCase = true) ||
                    !entry.optBoolean("is_active")) continue
                val url = entry.optString("url").trim()
                val uri = runCatching { URI(url) }.getOrNull() ?: continue
                if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank() || uri.userInfo != null) continue
                val grid = entry.optString("grid_locator").trim().uppercase()
                val point = maidenheadPoint(grid) ?: continue
                val name = if (entry.isNull("name")) "" else directoryText(entry.optString("name"))
                val users = entry.optInt("users", -1).takeIf { it >= 0 && entry.optBoolean("users_poll_ok", true) }
                add(InternetServer(url, name.ifBlank { uri.host }, grid, point.lon.toFloat(), point.lat.toFloat(),
                    users, emptyList(), ReceiverSource.OPEN_WEB_RX))
            }
        }.distinctBy { it.key }
        require(result.isNotEmpty()) { "Empty receiver directory" }
        return result
    }
}
