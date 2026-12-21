package com.example.sdr

import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.sdr.decoders.cw.CwBackend
import com.example.sdr.decoders.cw.CwDecodeWorker
import com.example.sdr.decoders.cw.CwFormerDecoder
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.*

@RunWith(AndroidJUnit4::class)
class CwFormerAndroidTest {
    private val expected = "CQ TEST DE CQ TEST"

    private fun morse(rate: Int, tailUnits: Int = 100): ShortArray {
        val patterns = mapOf('C' to "-.-.", 'Q' to "--.-", 'T' to "-", 'E' to ".", 'S' to "...", 'D' to "-..")
        val samples = ArrayList<Short>()
        fun segment(units: Int, mark: Boolean) {
            repeat((units * .06 * rate).roundToInt()) {
                samples.add((if (mark) 22000 * sin(2 * PI * 700 * samples.size / rate) else 0.0).roundToInt().toShort())
            }
        }
        segment(10, false)
        for (char in expected) {
            if (char == ' ') segment(4, false)
            else {
                patterns.getValue(char).forEachIndexed { j, symbol ->
                    segment(if (symbol == '-') 3 else 1, true)
                    if (j < patterns.getValue(char).lastIndex) segment(1, false)
                }
                segment(3, false)
            }
        }
        segment(tailUnits, false)
        return samples.toShortArray()
    }

    @Test fun migratesDeepCwOnceAndDecodesWithCwFormer() {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("test_$name", mode)
        }
        val preferences = context.getSharedPreferences("cw_decoder", Context.MODE_PRIVATE)
        fun restoredBackend(): CwBackend {
            val worker = CwDecodeWorker(context)
            return try { worker.backend } finally { worker.close() }
        }

        preferences.edit { clear() }
        try {
            assertEquals(CwBackend.CLASSIC, restoredBackend())
            preferences.edit { putString("backend", "DEEPCW") }
            val worker = CwDecodeWorker(context)
            try {
                assertEquals(CwBackend.CWFORMER, worker.backend)
                assertEquals("CWFORMER", preferences.getString("backend", null))
                assertFalse(worker.decodingEnabled)
                worker.configure(true, 7_030_000)
                worker.requestDecoding(true)
                val pcm = morse(8000)
                worker.offer(pcm, pcm.size, 8000, 1)
                val deadline = System.nanoTime() + 10_000_000_000L
                while (worker.snapshot().text.trim() != expected && System.nanoTime() < deadline) Thread.sleep(20)
                assertEquals(worker.snapshot().status, expected, worker.snapshot().text.trim())
                worker.configure(true, 7_031_000)
                assertEquals("", worker.snapshot().text)
                worker.requestDecoding(false)
                assertFalse(worker.acceptsAudio())
            } finally { worker.close() }

            assertEquals(CwBackend.CWFORMER, restoredBackend())
            preferences.edit { putString("backend", "CLASSIC") }
            assertEquals(CwBackend.CLASSIC, restoredBackend())
            preferences.edit { putString("backend", "UNKNOWN") }
            assertEquals(CwBackend.CLASSIC, restoredBackend())
        } finally { preferences.edit { clear() } }
    }

    @Test fun continuousMorseBeyondPositionTable() {
        val rate = 16000
        val phrase = morse(rate, tailUnits = 0)
        // Keep transmitting past 16384 encoder frames (327.68 s) without a silence reset.
        val repeats = 345 * rate / phrase.size + 1
        CwFormerDecoder(ApplicationProvider.getApplicationContext()).use { decoder ->
            repeat(repeats) { decoder.process(phrase, rate, 1) }
            decoder.process(ShortArray(rate * 2), rate, 1)
            val decoded = decoder.information().text.filterNot { it.isWhitespace() }
            val suffix = expected.repeat(4).replace(" ", "")
            assertTrue("Unexpected ending: ${decoded.takeLast(suffix.length)}", decoded.endsWith(suffix))
        }
    }

    @Test fun streamingStateResamplingAndReset() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (rate in listOf(8000, 12000, 48000)) CwFormerDecoder(context).use { decoder ->
            val pcm = morse(rate)
            var maxMs = 0L
            var position = 0
            while (position < pcm.size) {
                val end = min(pcm.size, position + 997)
                val block = pcm.copyOfRange(position, end)
                if (rate == 48000) decoder.process(ShortArray(block.size * 2) { block[it / 2] }, rate, 2)
                else decoder.process(block, rate, 1)
                position = end
                maxMs = max(maxMs, decoder.inferenceMs)
            }
            Log.i("CwFormerTest", "$rate Hz: ${decoder.information()}, max inference $maxMs ms")
            assertEquals("rate=$rate", expected, decoder.information().text.trim())
            assertTrue("Must keep up with 500 ms chunks: $maxMs ms", maxMs < 500)
            decoder.reset()
            decoder.process(ShortArray(rate * 7), rate, 1)
            assertEquals("", decoder.information().text.trim())
        }
    }
}
