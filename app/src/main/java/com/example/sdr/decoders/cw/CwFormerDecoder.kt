package com.example.sdr.decoders.cw

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.*

/** CWformer v0.2.0 streaming ONNX adapter. All mutable state belongs to the CW worker. */
internal class CwFormerDecoder(context: Context) : AutoCloseable {
    private companion object {
        const val CACHE_FRAMES = 250
        const val ROPE_POSITIONS = 16384
        const val ROPE_BASE = 10000.0
    }

    private val env = OrtEnvironment.getEnvironment()
    private val assets = context.assets
    private val config = JSONObject(assets.open("cwformer/mel_config.json").bufferedReader().use { it.readText() })
    private val rate = config.getInt("sample_rate")
    private val fft = config.getInt("n_fft")
    private val hop = config.getInt("hop_length")
    private val mels = config.getInt("n_mels")
    private val frequencies = fft / 2 + 1
    private val layers = config.getInt("n_layers")
    private val heads = config.getInt("n_heads")
    private val keySize = config.getInt("d_k")
    private val width = config.getInt("d_model")
    private val chunk = FloatArray(rate / 2)
    private var chunkCount = 0
    private val window = table("mel_window.f32", fft)
    private val basis = table("mel_basis.f32", mels * frequencies)
    // Only bins used by the exported filterbank need a DFT (including tiny boundary weights).
    private val activeBins = (0 until frequencies).filter { b -> (0 until mels).any { basis[it * frequencies + b] != 0f } }
    private val cosines = activeBins.map { b -> DoubleArray(fft) { cos(2 * PI * b * it / fft) } }
    private val sines = activeBins.map { b -> DoubleArray(fft) { sin(2 * PI * b * it / fft) } }
    private var overlap = FloatArray(fft / 2)
    // Direct, native-order storage lets ORT wrap the input without copying it into a new buffer.
    private class State(val name: String, vararg dimensions: Int) {
        private val initialShape = LongArray(dimensions.size) { dimensions[it].toLong() }
        val shape = initialShape.copyOf()
        val values: FloatBuffer = ByteBuffer.allocateDirect(dimensions.fold(Float.SIZE_BYTES, Int::times))
            .order(ByteOrder.nativeOrder()).asFloatBuffer()

        fun clear() {
            initialShape.copyInto(shape)
            values.clear()
            while (values.hasRemaining()) values.put(0f)
            values.rewind()
        }

        fun load(tensor: OnnxTensor) {
            val source = tensor.floatBuffer
            // The first subsampling buffer can shrink after the initial chunk.
            tensor.info.shape.copyInto(shape)
            values.clear()
            values.put(source)
            values.flip()
        }
    }

    // The exported model returns K/V pairs first, followed by convolution and subsampling state.
    private val attention = List(layers * 2) { index ->
        val kind = if (index % 2 == 0) "k" else "v"
        State("kv_${kind}_layer${index / 2}", 1, heads, CACHE_FRAMES, keySize)
    }
    private val convolution = List(layers) { layer ->
        State("conv_buf_layer$layer", 1, width, config.getInt("conv_kernel") - 1)
    } + listOf(
        State("sub_buf1", 1, 1, 2, mels),
        State("sub_buf2", 1, config.getInt("subsample_channels"), 2, (mels + 1) / 2),
    )
    private val states = attention + convolution
    private var position = 0L
    private var inputRate = 0
    private var inputChannels = 0
    private var sourceIndex = 0L
    private var nextPosition = 0.0
    private var previous = 0f
    private var previousToken = -1
    private var framesSinceEmission = 0
    private var emitted = false
    private val text = StringBuilder()
    private val vocabulary = listOf("<blank>", " ") + ('A'..'Z').map { it.toString() } +
        ('0'..'9').map { it.toString() } + ".,?/(&=+".map { it.toString() } + listOf("AR", "SK", "BT", "KN", "AS", "CT")
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        assets.open("cwformer/model.onnx").use { env.createSession(it.readBytes(), options) }
    }
    var inferenceMs = 0L; private set

    init { resetState() }

    private fun table(name: String, size: Int): FloatArray {
        val bytes = assets.open("cwformer/$name").use { it.readBytes() }
        check(bytes.size == size * 4) { "Invalid CWformer feature table: $name" }
        return FloatArray(size).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
    }

    private fun resetState() {
        position = 0
        for (state in attention) {
            state.shape[2] = 0
            state.values.clear()
            state.values.limit(0)
        }
        for (state in convolution) state.clear()
    }

    fun process(samples: ShortArray, sampleRate: Int, channels: Int) {
        require(sampleRate in 4000..48000 && channels in 1..2 && samples.size % channels == 0)
        if (inputRate != 0 && (inputRate != sampleRate || inputChannels != channels)) reset()
        inputRate = sampleRate; inputChannels = channels
        for (i in 0 until samples.size / channels) {
            val value = if (channels == 2) (samples[i * 2].toInt() + samples[i * 2 + 1]) / 65536f else samples[i] / 32768f
            while (nextPosition <= sourceIndex) {
                val fraction = (nextPosition - (sourceIndex - 1)).coerceIn(0.0, 1.0).toFloat()
                chunk[chunkCount++] = previous + (value - previous) * fraction
                nextPosition += sampleRate.toDouble() / rate
                if (chunkCount == chunk.size) {
                    val started = System.nanoTime()
                    infer()
                    inferenceMs = (System.nanoTime() - started) / 1_000_000
                    chunkCount = 0
                }
            }
            previous = value; sourceIndex++
        }
    }

    private fun features(): FloatArray {
        val audio = overlap + chunk
        val frames = (audio.size - fft) / hop + 1
        val features = FloatArray(frames * mels)
        val frame = FloatArray(fft)
        val power = DoubleArray(frequencies)
        for (t in 0 until frames) {
            for (j in 0 until fft) frame[j] = audio[t * hop + j] * window[j]
            for ((index, bin) in activeBins.withIndex()) {
                var real = 0.0; var imaginary = 0.0
                for (j in 0 until fft) { real += frame[j] * cosines[index][j]; imaginary -= frame[j] * sines[index][j] }
                power[bin] = real * real + imaginary * imaginary
            }
            for (m in 0 until mels) {
                var sum = 0.0
                for (b in activeBins) sum += power[b] * basis[m * frequencies + b]
                features[t * mels + m] = ln(sum + 1e-6).toFloat()
            }
        }
        overlap = audio.copyOfRange(frames * hop, audio.size)
        return features
    }

    // CWformer stores split-half RoPE keys. Move their origin along with pos_offset
    // so relative angles survive the table boundary. Values and CTC state stay intact.
    private fun rebasePositions() {
        val shift = position - CACHE_FRAMES
        val half = keySize / 2
        val cosShift = FloatArray(half)
        val sinShift = FloatArray(half)
        for (i in 0 until half) {
            val angle = shift * ROPE_BASE.pow(-i.toDouble() / half)
            cosShift[i] = cos(angle).toFloat()
            sinShift[i] = sin(angle).toFloat()
        }
        for (layer in 0 until layers) {
            val keys = attention[layer * 2].values
            for (row in 0 until keys.limit() step keySize) {
                for (i in 0 until half) {
                    val x = keys[row + i]
                    val y = keys[row + half + i]
                    keys.put(row + i, x * cosShift[i] + y * sinShift[i])
                    keys.put(row + half + i, y * cosShift[i] - x * sinShift[i])
                }
            }
        }
        position -= shift
    }

    private fun infer() {
        val features = features()
        val melFrames = features.size / mels
        // The first convolution halves the time dimension, rounding up.
        if (position + (melFrames + 1) / 2 > ROPE_POSITIONS) rebasePositions()
        val inputs = linkedMapOf<String, OnnxTensor>()
        try {
            inputs["mel_chunk"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(features), longArrayOf(1, melFrames.toLong(), mels.toLong()))
            inputs["pos_offset"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(position)), longArrayOf(1))
            for (state in states) inputs[state.name] = OnnxTensor.createTensor(env, state.values, state.shape)
            session.run(inputs).use { result ->
                val scores = result[0] as OnnxTensor
                val shape = scores.info.shape
                check(shape.size == 3 && shape[1] == 1L && shape[2] == vocabulary.size.toLong()) { "Unexpected CWformer output" }
                val values = scores.floatBuffer
                for (t in 0 until shape[0].toInt()) {
                    var best = 0; var maximum = Float.NEGATIVE_INFINITY
                    repeat(vocabulary.size) { c -> val value = values.get(); if (value > maximum) { maximum = value; best = c } }
                    framesSinceEmission++
                    if (best != 0 && best != previousToken) {
                        text.append(vocabulary[best]); framesSinceEmission = 0; emitted = true
                    }
                    previousToken = best
                }
                position = (result[1] as OnnxTensor).longBuffer.get(0)
                var output = 2
                // session.run is synchronous. Only overwrite the input buffers after it returns.
                for (state in attention) {
                    val tensor = result[output++] as OnnxTensor
                    val length = tensor.info.shape[2].toInt()
                    val kept = minOf(length, CACHE_FRAMES)
                    val source = tensor.floatBuffer
                    state.shape[2] = kept.toLong()
                    state.values.clear()
                    for (head in 0 until heads) {
                        val end = (head + 1) * length * keySize
                        source.limit(end)
                        source.position(end - kept * keySize)
                        state.values.put(source)
                    }
                    state.values.flip()
                }
                for (state in convolution) state.load(result[output++] as OnnxTensor)
            }
        } finally { inputs.values.forEach { it.close() } }
        if (text.length > 512) text.delete(0, text.length - 512)
        // Clear stale attention after five seconds without emitted symbols, retaining transcript and STFT overlap.
        if (emitted && framesSinceEmission >= 250) { resetState(); framesSinceEmission = 0 }
    }

    fun information() = CwInformation(text = text.toString().trimStart())
    fun reset() {
        resetState(); overlap = FloatArray(fft / 2); chunkCount = 0
        inputRate = 0; inputChannels = 0; sourceIndex = 0; nextPosition = 0.0; previous = 0f
        previousToken = -1; framesSinceEmission = 0; emitted = false; text.clear(); inferenceMs = 0
    }
    override fun close() = session.close()
}
