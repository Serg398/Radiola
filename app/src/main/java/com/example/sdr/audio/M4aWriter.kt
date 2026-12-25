package com.example.sdr.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteOrder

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

internal fun encodeM4a(fd: FileDescriptor, rate: Int, channels: Int, feed: ((ShortArray, Int) -> Unit) -> Unit) {
    require(channels in 1..2 && rate in 4000..96000)
    // Some WebSDR servers use non-AAC rates (e.g. 7812 Hz).
    val outputRate = when (rate) {
        8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000 -> rate
        else -> 48000
    }
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, outputRate, channels).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, minOf(128000, outputRate * 3 * channels))
    }
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val info = MediaCodec.BufferInfo()
            var track = -1
            var frames = 0L
            var samplesWritten = false
            fun drain(wait: Boolean) {
                val deadline = SystemClock.elapsedRealtime() + 3000
                while (true) {
                    when (val index = codec.dequeueOutputBuffer(info, if (wait) 10000L else 0L)) {
                        MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!wait) return
                            check(SystemClock.elapsedRealtime() < deadline) { "AAC drain timeout" }
                        }
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                        }
                        else -> if (index >= 0) {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(index)), info)
                                samplesWritten = true
                            }
                            codec.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }
            fun input(): Int {
                val deadline = SystemClock.elapsedRealtime() + 3000
                while (true) {
                    drain(false)
                    val index = codec.dequeueInputBuffer(10000)
                    if (index >= 0) return index
                    check(SystemClock.elapsedRealtime() < deadline) { "AAC input timeout" }
                }
            }
            fun append(samples: ShortArray, size: Int) {
                var offset = 0
                while (offset < size) {
                    val index = input()
                    val buffer = checkNotNull(codec.getInputBuffer(index)).order(ByteOrder.nativeOrder()).asShortBuffer()
                    val count = minOf(size - offset, buffer.remaining() / channels * channels)
                    check(count > 0)
                    buffer.put(samples, offset, count)
                    codec.queueInputBuffer(index, 0, count * 2, frames * 1000000 / outputRate, 0)
                    frames += count / channels
                    offset += count
                }
            }
            if (rate == outputRate) feed(::append)
            else {
                val converter = RecordingResampler(rate, outputRate, channels)
                feed { data, count -> converter.convert(data, count, ::append) }
            }
            codec.queueInputBuffer(input(), 0, 0, frames * 1000000 / outputRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
            check(samplesWritten)
            muxer.stop()
        } finally { muxer.release() }
    } finally { codec.release() }
}

internal class RecordingResampler(private val rate: Int, private val target: Int, private val channels: Int) {
    private val previous = ShortArray(channels)
    private val output = ShortArray(4096)
    private var phase = 0
    private var initialized = false

    fun convert(data: ShortArray, count: Int, emit: (ShortArray, Int) -> Unit) {
        var size = 0
        for (i in 0 until count step channels) {
            if (!initialized) {
                data.copyInto(previous, 0, i, i + channels)
                initialized = true
            }
            while (phase < target) {
                for (c in 0 until channels) {
                    val a = previous[c].toInt()
                    output[size++] = (a + (data[i + c] - a) * (phase.toFloat() / target)).toInt().toShort()
                }
                if (size == output.size) {
                    emit(output, size)
                    size = 0
                }
                phase += rate
            }
            phase -= target
            data.copyInto(previous, 0, i, i + channels)
        }
        if (size > 0) emit(output, size)
    }
}
