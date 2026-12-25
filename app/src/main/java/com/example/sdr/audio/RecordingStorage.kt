package com.example.sdr.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileDescriptor

internal fun saveRecording(context: Context, name: String, write: (FileDescriptor) -> Unit) {
    val music = Environment.DIRECTORY_MUSIC
    if (Build.VERSION.SDK_INT < 29) {
        @Suppress("DEPRECATION")
        val directory = File(Environment.getExternalStoragePublicDirectory(music), "Radiola")
        check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, name)
        check(file.createNewFile())
        try {
            file.outputStream().use { write(it.fd) }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf("audio/mp4"), null)
        return
    }
    val resolver = context.contentResolver
    val metadata = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, name)
        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
        put(MediaStore.Audio.Media.RELATIVE_PATH, "$music/Radiola")
        put(MediaStore.Audio.Media.IS_PENDING, 1)
    }
    val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, metadata))
    try {
        checkNotNull(resolver.openFileDescriptor(uri, "rw")).use { write(it.fileDescriptor) }
        metadata.clear()
        metadata.put(MediaStore.Audio.Media.IS_PENDING, 0)
        check(resolver.update(uri, metadata, null, null) == 1)
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
}
