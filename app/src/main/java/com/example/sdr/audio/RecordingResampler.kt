package com.example.sdr.audio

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
