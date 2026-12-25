package com.example.sdr

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.sdr.decoders.sstv.SstvDecodeWorker
import com.example.sdr.decoders.sstv.SstvStatus
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SstvAndroidTest {
    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue("SSTV worker timed out", condition())
    }
    private fun feed(worker: SstvDecodeWorker, pcm: ShortArray, start: Int = 0, end: Int = pcm.size) {
        var offset = start
        while (offset < end) {
            val count = minOf(1200, end - offset)
            // Borrowed audio callbacks may refer to only the middle of their source buffer.
            val padded = ShortArray(count + 40)
            pcm.copyInto(padded, 20, offset, offset + count)
            worker.offer(padded, count, 12000, 1, offset = 20)
            padded.fill(0) // The worker must own its asynchronous input.
            offset += count
            Thread.sleep(5)
        }
    }
    @Test fun workerPublishesPartialScottieAndThenSwitchesToVis() {
        SstvDecodeWorker().use { worker ->
            worker.configure(true, 14_230_000)
            worker.enable(true)
            feed(worker, SstvTestSignal.scottie(lines = 20, s2 = true), start = 24000)
            await { (worker.snapshot().image?.lines ?: 0) >= 8 }
            val partial = worker.snapshot().image!!
            assertEquals("Scottie 2", partial.mode)
            assertTrue(partial.withoutVis)
            feed(worker, SstvTestSignal.martin(lines = 18, m2 = true), start = 24000)
            await { worker.snapshot().image?.mode == "Martin 2" }
            assertTrue(worker.snapshot().image!!.withoutVis)
            feed(worker, SstvTestSignal.martin(m2 = true))
            await { worker.snapshot().image?.withoutVis == false }
            assertEquals("Martin 2", worker.snapshot().image!!.mode)
        }
    }
    @Test fun receivesImmutablePictureAndRetuneCannotPublishOldWork() {
        SstvDecodeWorker().use { worker ->
            worker.configure(true, 14_230_000)
            assertFalse(worker.acceptsAudio())
            worker.enable(true)
            val pcm = SstvTestSignal.martin(m2 = true, lines = 24)
            val middle = pcm.size / 2
            feed(worker, pcm, end = middle)
            await { (worker.snapshot().image?.lines ?: 0) >= 3 }
            val first = worker.snapshot().image!!
            assertFalse(first.bitmap.isMutable)
            val png = java.io.ByteArrayOutputStream()
            assertTrue(first.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png))
            val encoded = png.toByteArray()
            val restored = android.graphics.BitmapFactory.decodeByteArray(encoded, 0, encoded.size)
            assertEquals(first.bitmap.getPixel(20, 2), restored.getPixel(20, 2))
            restored.recycle()
            feed(worker, pcm, start = middle)
            await { (worker.snapshot().image?.lines ?: 0) > first.lines + 2 }
            val next = worker.snapshot().image!!
            assertNotSame(first.bitmap, next.bitmap)
            val row = first.lines + 1
            assertEquals(Color.BLACK, first.bitmap.getPixel(140, row))
            assertTrue(Color.red(next.bitmap.getPixel(140, row)) > 200)
            worker.configure(true, 14_231_000)
            await { worker.snapshot().image == null }
            Thread.sleep(100)
            assertNull(worker.snapshot().image)
            assertTrue(worker.acceptsAudio())
            worker.enable(false)
            assertFalse(worker.acceptsAudio())
            assertEquals(SstvStatus.PAUSED, worker.snapshot().status)
        }
    }
    @Test fun sessionRestartsSstvAfterReconnectAndKeepsManualPause() {
        com.example.sdr.decoders.SessionDecoders().use { decoders ->
            decoders.select(com.example.sdr.decoders.DecoderSelection.Sstv)
            decoders.tune(DemodulationMode.USB, 14_230_000)
            decoders.sstv.enable(true)
            decoders.stop()
            assertEquals(SstvStatus.STOPPED, decoders.sstv.snapshot().status)
            decoders.tune(DemodulationMode.USB, 14_230_000)
            assertEquals(SstvStatus.WAITING, decoders.sstv.snapshot().status)
            decoders.sstv.enable(false)
            decoders.stop()
            decoders.tune(DemodulationMode.USB, 14_230_000)
            assertFalse(decoders.sstv.decoding)
            assertEquals(SstvStatus.READY, decoders.sstv.snapshot().status)
        }
    }

    @Test fun overloadStopsInsteadOfStitchingMissingAudioIntoAPicture() {
        val worker = SstvDecodeWorker()
        worker.configure(true, 14_230_000); worker.enable(true)
        worker.offer(ShortArray(36_000), 36_000, 12000, 1)
        assertFalse(worker.acceptsAudio())
        assertEquals(SstvStatus.AUDIO_GAP, worker.snapshot().status)
        worker.clear(); worker.enable(true)
        assertTrue(worker.acceptsAudio())
        assertEquals(SstvStatus.WAITING, worker.snapshot().status)
        worker.close()
        assertFalse(worker.acceptsAudio())
    }
    @Test fun native48kAudioHasRealTimeDecodingHeadroom() {
        val pcm = SstvTestSignal.martin(rate = 48000, m2 = true)
        val engine = com.example.sdr.thirdparty.robot36.RadiolaSstvEngine(48000, "Auto")
        val started = android.os.Debug.threadCpuTimeNanos()
        engine.process(pcm, 0, pcm.size, 1)
        val cpuNs = android.os.Debug.threadCpuTimeNanos() - started
        val audioNs = pcm.size * 1_000_000_000L / 48000
        android.util.Log.i("SstvBenchmark", "audioMs=${audioNs / 1_000_000} dspCpuMs=${cpuNs / 1_000_000}")
        assertTrue("SSTV cannot keep up with native audio: cpu=$cpuNs audio=$audioNs", cpuNs < audioNs / 2)
        assertTrue(engine.lines >= 8)
    }
}
