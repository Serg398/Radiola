package com.example.sdr

import com.example.sdr.decoders.fax.FaxDecoder
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class FaxDecoderTest {
    private fun signal(rate: Int, seconds: Double, frequency: (Double) -> Double): ShortArray {
        var phase = 0.0
        return ShortArray((rate * seconds).roundToInt()) { i ->
            phase += 2 * PI * frequency(i.toDouble() / rate) / rate
            (20000 * cos(phase)).roundToInt().toShort()
        }
    }
    private fun feed(decoder: FaxDecoder, pcm: ShortArray, rate: Int, stereo: Boolean = false) {
        var offset = 0
        while (offset < pcm.size) {
            val block = pcm.copyOfRange(offset, min(pcm.size, offset + 997))
            decoder.process(if (stereo) ShortArray(block.size * 2) { block[it / 2] } else block, rate, if (stereo) 2 else 1)
            offset += block.size
        }
    }
    @Test fun reconstructsBlackWhiteLinesAcrossRatesAndPcmBoundaries() {
        for (rate in listOf(8000, 12000, 48000)) {
            val lines = ArrayList<ByteArray>()
            val decoder = FaxDecoder(onLine = lines::add)
            decoder.manualStart()
            feed(decoder, signal(rate, 4.5) { t -> if (t % .5 < .25) 1500.0 else 2300.0 }, rate, rate == 48000)
            assertEquals("line clock at $rate", 9, lines.size)
            val row = lines.last()
            assertEquals(1809, row.size)
            fun mean(start: Int, end: Int) = (start until end).map { row[it].toInt() and 255 }.average()
            assertTrue("Black polarity at $rate", mean(200, 600) < 30)
            assertTrue("White polarity at $rate", mean(1100, 1500) > 225)
        }
    }
    @Test fun automaticStartPhasingAndStop() {
        val lines = ArrayList<ByteArray>(); var starts = 0
        val decoder = FaxDecoder(onStart = { starts++ }, onLine = lines::add)
        val rate = 12000
        feed(decoder, signal(rate, 12.0) { t ->
            when {
                t < 2.0 -> if ((t * 300) % 1 < .5) 1500.0 else 2300.0
                t < 7.0 -> if ((t - 2) % .5 < .025) 1500.0 else 2300.0
                t < 10.0 -> if ((t - 7) % .5 < .25) 1500.0 else 2300.0
                else -> if ((t * 450) % 1 < .5) 1500.0 else 2300.0
            }
        }, rate)
        assertEquals(1, starts)
        assertEquals("Every image row exactly once", 6, lines.size)
        assertFalse(decoder.receiving)
        assertEquals("Complete", decoder.status)
    }
    @Test fun formatChangesLineClockAndWidth() {
        val lines = ArrayList<ByteArray>()
        val decoder = FaxDecoder(lpm = 60, ioc = 288, onLine = lines::add)
        decoder.manualStart()
        feed(decoder, signal(8000, 3.0) { 1900.0 }, 8000)
        assertEquals(3, lines.size)
        assertEquals(904, decoder.width)
        assertTrue(lines.last().map { it.toInt() and 255 }.average() in 115.0..140.0)
    }

    @Test fun stopDoesNotLeakIntoImageAtAnyLineSpeed() {
        for (lpm in listOf(60, 90, 120, 240)) {
            for (delay in listOf(0.0, .031, .195, .374, .491)) {
                val lines = ArrayList<ByteArray>()
                val decoder = FaxDecoder(lpm = lpm, onStart = lines::clear, onLine = lines::add)
                val period = 60.0 / lpm
                val start = delay + 3 + 10 * period
                val stop = start + 6 * period
                val rate = if (lpm == 90) 12000 else 8000
                decoder.manualStart()
                feed(decoder, signal(rate, stop + 2) { time ->
                    val t = time - delay
                    when {
                        t < 0 -> 1900.0
                        t < 3 -> if ((t * 300) % 1 < .5) 1500.0 else 2300.0
                        time < start -> if ((t - 3) % period < .05 * period) 1500.0 else 2300.0
                        time < stop -> if (((time - start) / period).toInt() % 2 == 0) 1500.0 else 2300.0
                        else -> if ((time - stop) * 450 % 1 < .5) 1500.0 else 2300.0
                    }
                }, rate)
                val context = "lpm=$lpm delay=$delay"
                assertEquals(context, "Complete", decoder.status)
                assertEquals(context, 6, lines.size)
                lines.forEachIndexed { i, row ->
                    val expected = if (i % 2 == 0) 0 else 255
                    val error = row.map { abs((it.toInt() and 255) - expected) }.average()
                    assertTrue("$context row=$i error=$error", error < 15)
                }
            }
        }
    }

    @Test fun manualReceptionDiscardsOnlyConfirmedStopRows() {
        for (lpm in listOf(60, 90, 120, 240)) {
            val lines = ArrayList<ByteArray>()
            val decoder = FaxDecoder(lpm = lpm, ioc = 288, onLine = lines::add)
            decoder.manualStart()
            feed(decoder, signal(12000, 4.0) { t ->
                if (t < 2) 1900.0 else if (t * 450 % 1 < .5) 1500.0 else 2300.0
            }, 12000)
            assertEquals("lpm=$lpm", lpm / 30, lines.size)
            assertEquals("Complete", decoder.status)
        }
    }

    @Test fun shortStopLikePatternIsRetainedWhenPictureResumes() {
        val lines = ArrayList<ByteArray>()
        val decoder = FaxDecoder(lpm = 240, onLine = lines::add)
        decoder.manualStart()
        feed(decoder, signal(8000, 2.0) { t ->
            when {
                t < .5 -> 1500.0
                t < 1 -> if (t * 450 % 1 < .5) 1500.0 else 2300.0
                else -> 2300.0
            }
        }, 8000)
        assertTrue(decoder.receiving)
        assertEquals(8, lines.size)
        assertTrue((lines.first()[100].toInt() and 255) < 30)
        assertTrue((lines.last()[100].toInt() and 255) > 225)
    }
}
