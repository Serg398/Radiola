package com.example.sdr.sources

import android.util.AtomicFile
import android.util.Log
import androidx.core.util.writeBytes
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.toByteString
import org.json.JSONException
import org.json.JSONObject

internal class CatalogDownload(
    directory: File,
    private val url: String = "https://193.247.73.35/api/v1/servers.json",
) {
    private val cache = AtomicFile(File(directory, "servers-v2.json"))
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    fun cached(): LocalCatalog? = try {
        decode(cache.readFully())
    } catch (_: FileNotFoundException) {
        null
    } catch (e: IOException) {
        Log.w(TAG, "Cannot read catalog", e)
        null
    } catch (e: JSONException) {
        Log.w(TAG, "Invalid cached catalog", e)
        null
    }

    // A 304 keeps the existing instance and avoids rebuilding the map and list.
    fun refresh(current: LocalCatalog): LocalCatalog? = try {
        val request = Request.Builder().url(url).apply {
            current.etag?.let { header("If-None-Match", it) }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 304 && current.etag != null) return@use current
            if (response.code != 200) throw IOException("Catalog HTTP " + response.code)
            val source = response.body?.source() ?: throw IOException("Missing catalog body")
            if (source.request(MAX_BYTES + 1)) throw IOException("Catalog too large")
            val bytes = source.readByteArray()
            val catalog = decode(bytes)
            cache.writeBytes(bytes)
            catalog
        }
    } catch (e: IOException) {
        Log.w(TAG, "Cannot update catalog", e)
        null
    } catch (e: JSONException) {
        Log.w(TAG, "Invalid catalog response", e)
        null
    }

    private fun decode(bytes: ByteArray): LocalCatalog {
        // The directory API uses the quoted SHA-256 of the JSON as its ETag.
        val body = bytes.toByteString()
        return parseLocalServers(JSONObject(body.utf8()), "\"" + body.sha256().hex() + "\"")
    }

    private companion object {
        const val TAG = "ServerCatalog"
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}
