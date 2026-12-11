package com.example.sdr

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** Independent continuous-phase transmitter fixture; timings follow the Dayton SSTV mode paper. */
internal object SstvTestSignal {
    private val colors = intArrayOf(0xff0000, 0x00ff00, 0x0000ff, 0xffffff, 0, 0xffff00, 0x00ffff, 0xff00ff)
    private class Signal(val rate: Int) {
        val data = ByteArrayOutputStream()
        var phase = 0.0
        var target = 0.0
        var written = 0
        fun tone(seconds: Double, frequency: Double) {
            target += seconds * rate
            while (written < target.roundToInt()) {
                phase += 2 * PI * frequency / rate
                if (phase > 2 * PI) phase -= 2 * PI
                val sample = (20000 * cos(phase)).roundToInt()
                data.write(sample and 255); data.write((sample shr 8) and 255); written++
            }
        }
        fun header(vis: Int, badParity: Boolean) {
            tone(.1, 0.0); tone(.3, 1900.0); tone(.01, 1200.0); tone(.3, 1900.0); tone(.03, 1200.0)
            repeat(7) { tone(.03, if (vis and (1 shl it) != 0) 1100.0 else 1300.0) }
            val parity = (Integer.bitCount(vis) % 2 != 0) xor badParity
            tone(.03, if (parity) 1100.0 else 1300.0); tone(.03, 1200.0)
        }
        fun rgb(seconds: Double, shift: Int) {
            colors.forEach { tone(seconds / colors.size, 1500.0 + 800.0 * ((it shr shift) and 255) / 255) }
        }
        fun gray(seconds: Double) {
            repeat(8) { tone(seconds / 8, 1500.0 + 800 * (16.0 + 219.0 * it / 7) / 255) }
        }
        fun finish(): ShortArray {
            tone(1.2, 1500.0)
            val bytes = data.toByteArray()
            return ShortArray(bytes.size / 2) { ((bytes[it * 2].toInt() and 255) or (bytes[it * 2 + 1].toInt() shl 8)).toShort() }
        }
    }
    fun martin(rate: Int = 12000, lines: Int = 12, m2: Boolean = false, badParity: Boolean = false): ShortArray {
        val s = Signal(rate); s.header(if (m2) 40 else 44, badParity)
        repeat(lines) {
            s.tone(.004862, 1200.0); s.tone(.000572, 1500.0)
            for (shift in listOf(8, 0, 16)) { s.rgb(if (m2) .073216 else .146432, shift); s.tone(.000572, 1500.0) }
        }
        return s.finish()
    }
    fun scottie(rate: Int = 12000, lines: Int = 12, s2: Boolean = false): ShortArray {
        val s = Signal(rate); s.header(if (s2) 56 else 60, false)
        // Scottie has an additional initial sync; subsequent syncs are between blue and red.
        s.tone(.009, 1200.0)
        repeat(lines) {
            s.tone(.0015, 1500.0); s.rgb(if (s2) .088064 else .138240, 8)
            s.tone(.0015, 1500.0); s.rgb(if (s2) .088064 else .138240, 0)
            s.tone(.009, 1200.0); s.tone(.0015, 1500.0); s.rgb(if (s2) .088064 else .138240, 16)
        }
        return s.finish()
    }
    fun robot36(rate: Int = 12000, lines: Int = 12): ShortArray {
        val s = Signal(rate); s.header(8, false)
        repeat(lines) { line ->
            s.tone(.009, 1200.0); s.tone(.003, 1500.0); s.gray(.088)
            s.tone(.0045, if (line % 2 == 0) 1500.0 else 2300.0)
            s.tone(.0015, 1900.0); s.tone(.044, 1500.0 + 800.0 * 128 / 255)
        }
        return s.finish()
    }
    fun pd120(rate: Int = 12000, pairs: Int = 8): ShortArray {
        val s = Signal(rate); s.header(95, false)
        repeat(pairs) {
            s.tone(.02, 1200.0); s.tone(.00208, 1500.0); s.gray(.1216)
            s.tone(.1216, 1500.0 + 800.0 * 128 / 255); s.tone(.1216, 1500.0 + 800.0 * 128 / 255); s.gray(.1216)
        }
        return s.finish()
    }
}
