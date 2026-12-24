package com.example.sdr.decoders.fax

import com.example.sdr.decoders.FaxFormat
import kotlin.math.*

private const val APT_WINDOW = 4000 // 500 ms at the internal 8 kHz sample rate
private const val APT_THRESHOLD = .45

/** Streaming USB audio -> FM subcarrier -> grayscale scan lines. No Android dependencies. */
internal class FaxDecoder(
    val lpm: Int = 120, val ioc: Int = 576,
    private val onStart: () -> Unit = {},
    private val onLine: (ByteArray) -> Unit,
) {
    val width = (PI * ioc).toInt()
    var status = "Waiting for start"; private set
    var receiving = false; private set
    private var phasing = false
    private var phaseLines = 0
    private var firstImageRow: ByteArray? = null
    private var lineStopReal = 0.0
    private var lineStopImaginary = 0.0
    private var linePower = 0.0
    // At most 1.5 seconds for two consecutive half-second windows, plus a partial row.
    private val stopCandidates = ArrayDeque<ByteArray>()
    private val lineSamples = 8000.0 * 60 / lpm
    private val candidateLimit = ceil(3 * APT_WINDOW / lineSamples).toInt() + 1
    private var linePosition = 0.0
    private val sums = DoubleArray(width)
    private val counts = IntArray(width)
    private var sourceIndex = 0L
    private var nextSample = 0.0
    private var previous = 0.0
    private var inputRate = 0
    private var oscillator = 0
    private val cosines = DoubleArray(160) { cos(2 * PI * 38 * it / 160) }
    private val sines = DoubleArray(160) { -sin(2 * PI * 38 * it / 160) }
    private val real = DoubleArray(3)
    private val imaginary = DoubleArray(3)
    private val alpha = 1 - exp(-2 * PI * 700 / 8000)
    private var lastReal = 0.0
    private var lastImaginary = 0.0
    private var aptIndex = 0
    private var aptSamples = 0
    private var aptPower = 0.0
    private var energy = 0.0
    private val aptReal = DoubleArray(2)
    private val aptImaginary = DoubleArray(2)
    private var startWindows = 0
    private var stopWindows = 0
    private val aptCos = Array(2) { kind -> DoubleArray(160) { cos(2 * PI * (if (kind == 0) 6 else 9) * it / 160) } }
    private val aptSin = Array(2) { kind -> DoubleArray(160) { sin(2 * PI * (if (kind == 0) 6 else 9) * it / 160) } }

    init { require(FaxFormat(lpm, ioc).valid) }

    fun manualStart() {
        beginImage(automatic = false)
    }

    private fun beginImage(automatic: Boolean) {
        receiving = true
        phasing = automatic
        phaseLines = 0
        firstImageRow = null
        stopCandidates.clear()
        linePosition = 0.0
        resetLine()
        status = if (automatic) "Phasing" else "Receiving"
        onStart()
    }

    private fun resetLine() {
        sums.fill(0.0)
        counts.fill(0)
        linePower = 0.0
        lineStopReal = 0.0
        lineStopImaginary = 0.0
    }

    fun stop() {
        receiving = false
        phasing = false
        firstImageRow = null
        stopCandidates.clear()
        status = "Stopped"
    }

    fun process(samples: ShortArray, rate: Int, channels: Int) {
        require(rate in 4000..48000 && channels in 1..2 && samples.size % channels == 0)
        if (inputRate != 0 && inputRate != rate) {
            // Do not silently stitch unrelated sample clocks into one scan line.
            stop(); status = "Audio rate changed — restart Decode"
            sourceIndex = 0; nextSample = 0.0; previous = 0.0
            real.fill(0.0); imaginary.fill(0.0); lastReal = 0.0; lastImaginary = 0.0
        }
        inputRate = rate
        for (i in 0 until samples.size / channels) {
            val value = if (channels == 1) samples[i] / 32768.0 else (samples[2 * i].toInt() + samples[2 * i + 1]) / 65536.0
            while (nextSample <= sourceIndex) {
                val fraction = (nextSample - sourceIndex + 1).coerceIn(0.0, 1.0)
                demodulate(previous + (value - previous) * fraction)
                nextSample += rate / 8000.0
            }
            previous = value; sourceIndex++
        }
    }

    private fun tonePresent(real: Double, imaginary: Double, power: Double, samples: Double): Boolean =
        power > 1e-10 && 2 * (real * real + imaginary * imaginary) > APT_THRESHOLD * samples * power

    private fun demodulate(value: Double) {
        var r = value * cosines[oscillator]; var q = value * sines[oscillator]
        oscillator = (oscillator + 1) % 160
        for (stage in 0..2) {
            real[stage] += alpha * (r - real[stage]); imaginary[stage] += alpha * (q - imaginary[stage])
            r = real[stage]; q = imaginary[stage]
        }
        val delta = atan2(q * lastReal - r * lastImaginary, r * lastReal + q * lastImaginary)
        lastReal = r; lastImaginary = q
        val gray = ((delta * 8000 / (2 * PI) + 400) * 255 / 800).coerceIn(0.0, 255.0)
        val normalized = (gray - 127.5) / 127.5
        val power = normalized * normalized
        val stopReal = normalized * aptCos[1][aptIndex]
        val stopImaginary = normalized * aptSin[1][aptIndex]
        aptPower += power
        energy += r * r + q * q
        aptReal[0] += normalized * aptCos[0][aptIndex]
        aptImaginary[0] += normalized * aptSin[0][aptIndex]
        aptReal[1] += stopReal
        aptImaginary[1] += stopImaginary
        aptIndex = (aptIndex + 1) % 160
        if (++aptSamples == APT_WINDOW) {
            val valid = energy / aptSamples > 1e-7
            fun detected(k: Int) = valid && tonePresent(aptReal[k], aptImaginary[k], aptPower, aptSamples.toDouble())
            startWindows = if (detected(0)) startWindows + 1 else 0
            stopWindows = if (detected(1)) stopWindows + 1 else 0
            if (startWindows == 2 && !phasing) beginImage(automatic = true)
            if (stopWindows == 2 && receiving) {
                stop()
                status = "Complete"
            }
            aptSamples = 0; aptPower = 0.0; energy = 0.0; aptReal.fill(0.0); aptImaginary.fill(0.0)
        }
        if (!receiving) return
        if (linePosition < 0) {
            linePosition++
            return
        }
        // The scan clock and the 500 ms APT windows need not have the same boundaries.
        lineStopReal += stopReal
        lineStopImaginary += stopImaginary
        linePower += power
        val pixel = (linePosition * width / lineSamples).toInt().coerceIn(0, width - 1)
        sums[pixel] += gray; counts[pixel]++
        linePosition++
        if (linePosition >= lineSamples) {
            linePosition -= lineSamples
            val row = ByteArray(width) { (if (counts[it] > 0) sums[it] / counts[it] else 127.0).roundToInt().coerceIn(0, 255).toByte() }
            val stopLike = tonePresent(lineStopReal, lineStopImaginary, linePower, lineSamples)
            resetLine()
            if (phasing) handlePhasing(row)
            else if (stopLike) {
                // Keep suspected APT rows out of both preview and PNG until confirmed.
                if (stopCandidates.size >= candidateLimit) onLine(stopCandidates.removeFirst())
                stopCandidates.addLast(row)
            } else {
                while (stopCandidates.isNotEmpty()) onLine(stopCandidates.removeFirst())
                onLine(row)
            }
        }
    }

    private fun handlePhasing(row: ByteArray) {
        var dark = 0
        var white = 0
        var start = -1
        var previous = row.last().toInt() and 255
        for (i in row.indices) {
            val value = row[i].toInt() and 255
            if (value < 80) {
                dark++
                if (previous >= 80 && start < 0) start = i
            }
            if (value > 180) white++
            previous = value
        }
        if (start >= 0 && dark in (width * .02).toInt()..(width * .09).toInt() && white > width * .85) {
            firstImageRow = null
            // Shift the scan clock once, while still in the header. Rotating each
            // completed row would mix the end of one line with the next line.
            if (++phaseLines == 3) linePosition -= round(start * lineSamples / width)
            return
        }
        if (phaseLines < 3) return
        val first = firstImageRow
        if (first == null) {
            firstImageRow = row
            return
        }
        firstImageRow = null
        phasing = false
        status = "Receiving"
        onLine(first)
        onLine(row)
    }
}
