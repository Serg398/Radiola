package com.example.sdr

import com.example.sdr.thirdparty.robot36.RadiolaSstvEngine
import org.junit.Assert.*
import org.junit.Test

class SstvEngineTest {
    private fun decode(samples: ShortArray, rate: Int = 12000, chunk: Int = 997, mode: String = "Auto"): RadiolaSstvEngine {
        val engine = RadiolaSstvEngine(rate, mode)
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(chunk, samples.size - offset)
            engine.process(samples, offset, count, 1); offset += count
        }
        return engine
    }
    private fun colorBars(engine: RadiolaSstvEngine) {
        assertTrue("No received lines in ${engine.mode}: ${engine.lines}", engine.lines >= 8)
        val pixels = engine.copyPixels()
        val expected = intArrayOf(0xff0000, 0x00ff00, 0x0000ff, 0xffffff, 0, 0xffff00, 0x00ffff, 0xff00ff)
        expected.forEachIndexed { bar, color ->
            val actual = pixels[3 * engine.width + (bar * 2 + 1) * engine.width / 16]
            for (shift in listOf(16, 8, 0)) assertEquals("${engine.mode} bar=$bar channel=$shift", ((color shr shift) and 255).toDouble(),
                ((actual shr shift) and 255).toDouble(), 25.0)
        }
    }
    @Test fun martinAndScottieAutoDetectAndReconstructIndependentColorBars() {
        listOf(
            "Martin 1" to SstvTestSignal.martin(), "Martin 2" to SstvTestSignal.martin(m2 = true),
            "Scottie 1" to SstvTestSignal.scottie(), "Scottie 2" to SstvTestSignal.scottie(s2 = true)
        ).forEach { (name, pcm) ->
            val engine = decode(pcm)
            assertEquals(name, engine.mode); assertEquals(1L, engine.frameSequence)
            assertEquals(320, engine.width); assertEquals(256, engine.height); colorBars(engine)
        }
    }
    @Test fun robot36AndPd120DecodeGrayRampAndCompleteWholeFrames() {
        listOf("Robot 36 Color" to SstvTestSignal.robot36(lines = 240), "PD 120" to SstvTestSignal.pd120(pairs = 248)).forEach { (name, pcm) ->
            val engine = decode(pcm)
            assertEquals(name, engine.mode); assertEquals(engine.height, engine.lines)
            val pixels = engine.copyPixels()
            for (row in listOf(0, 6, engine.height - 1)) repeat(8) { bar ->
                val pixel = pixels[row * engine.width + (bar * 2 + 1) * engine.width / 16]
                for (shift in listOf(16, 8, 0)) assertEquals("$name row=$row gray=$bar channel=$shift", 255.0 * bar / 7,
                    ((pixel shr shift) and 255).toDouble(), 20.0)
            }
        }
    }
    @Test fun monoStereoAndArbitraryOffsetsHaveTheSamePixelsAtAllReceiverRates() {
        for (rate in listOf(8000, 12000, 48000)) {
            val pcm = SstvTestSignal.martin(rate, m2 = true)
            val mono = decode(pcm, rate, chunk = 131)
            colorBars(mono)
            val stereo = ShortArray(pcm.size * 2 + 40) { i -> if (i in 20 until pcm.size * 2 + 20) pcm[(i - 20) / 2] else 0 }
            val engine = RadiolaSstvEngine(rate, "Auto")
            var offset = 20
            while (offset < stereo.size - 20) {
                val count = minOf(754, stereo.size - 20 - offset)
                engine.process(stereo, offset, count, 2); offset += count
            }
            assertEquals(mono.lines, engine.lines); assertArrayEquals(mono.copyPixels(), engine.copyPixels())
        }
    }
    @Test fun silenceBadVisParityAndWrongLockedModeDoNotPublishAnImage() {
        assertEquals(-1, decode(ShortArray(12000 * 3)).lines)
        assertEquals(-1, decode(SstvTestSignal.martin(badParity = true)).lines)
        assertEquals(-1, decode(SstvTestSignal.martin(), mode = "Martin 2").lines)
    }
    @Test fun allSelectableModesExistInTheCore() {
        com.example.sdr.decoders.sstv.SstvDecodeWorker.MODES.filter { it != "Auto" }.forEach { mode ->
            assertEquals(mode, RadiolaSstvEngine(12000, mode).mode)
        }
    }
    @Test fun aNewHeaderChangesModeAndClearsThePreviousPicturesPixels() {
        val engine = decode(SstvTestSignal.martin(m2 = true, lines = 256))
        assertEquals(256, engine.lines)
        val oldPixels = engine.copyPixels()
        val second = SstvTestSignal.robot36()
        var offset = 0
        while (offset < second.size) {
            val count = minOf(997, second.size - offset)
            engine.process(second, offset, count, 1); offset += count
        }
        assertEquals(2L, engine.frameSequence)
        assertEquals("Robot 36 Color", engine.mode)
        assertEquals(240, engine.height)
        assertTrue(engine.lines in 8..30)
        assertEquals(0xff000000.toInt(), engine.copyPixels()[200 * 320 + 20])
        assertTrue(((oldPixels[200 * 320 + 20] shr 16) and 255) > 200)
    }
}
