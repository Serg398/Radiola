package com.example.sdr.audio

import android.content.ContentResolver
import android.content.ContentUris
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore.Audio.Media
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal data class Recording(
    val uri: Uri,
    val title: String,
    val mode: String?,
    val date: String,
    val time: String,
    val durationMs: Long,
)

internal suspend fun ContentResolver.deleteRecording(entry: Recording): Boolean = withContext(Dispatchers.IO) {
    try {
        delete(entry.uri, null, null) == 1
    } catch (error: Exception) {
        ensureActive()
        Log.w("RecordingLibrary", "Could not delete recording", error)
        false
    }
}

private val recordingName = Regex(
    """(\d{4})-(\d{2})-(\d{2})_(\d{2})-(\d{2})-(\d{2})_([\d.]+)MHz_(\w+)(?: \(\d+\))?\.m4a""",
    RegexOption.IGNORE_CASE
)

@OptIn(FlowPreview::class)
internal fun ContentResolver.recordings() = callbackFlow {
    val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) { trySend(true) }
    }
    registerContentObserver(Media.EXTERNAL_CONTENT_URI, true, observer)
    trySend(false)
    awaitClose { unregisterContentObserver(observer) }
}.conflate().debounce { change -> if (change) 150L else 0L }.map {
    val folder = Environment.DIRECTORY_MUSIC + "/Radiola/"
    val (where, path) = if (Build.VERSION.SDK_INT >= 29) {
        "${Media.RELATIVE_PATH} = ? AND ${Media.IS_PENDING} = 0" to folder
    } else {
        @Suppress("DEPRECATION")
        "${Media.DATA} LIKE ?" to "${Environment.getExternalStorageDirectory()}/$folder%"
    }
    val columns = arrayOf(Media._ID, Media.DISPLAY_NAME, Media.DURATION)
    checkNotNull(query(Media.EXTERNAL_CONTENT_URI, columns, where, arrayOf(path),
        "${Media.DATE_ADDED} DESC, ${Media._ID} DESC")).use { cursor ->
        val result = ArrayList<Recording>(cursor.count)
        while (cursor.moveToNext()) {
            val name = cursor.getString(1) ?: continue
            if (!name.endsWith(".m4a", ignoreCase = true)) continue
            val uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, cursor.getLong(0))
            val parts = recordingName.matchEntire(name)?.groupValues
            val date = if (parts == null) "" else "${parts[3]}.${parts[2]}.${parts[1]}"
            val time = if (parts == null) "" else "${parts[4]}:${parts[5]}:${parts[6]}"
            result.add(Recording(uri, parts?.get(7) ?: name.dropLast(4), parts?.get(8), date, time, cursor.getLong(2)))
        }
        result
    }
}.flowOn(Dispatchers.IO)
