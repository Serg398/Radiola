package com.example.sdr

import com.example.sdr.decoders.DecoderThread
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.SessionDecoders
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class DecoderThreadTest {
    @Test fun restartWhileConsumerIsFinishingUsesOneConsumer() {
        val first = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val resumed = CountDownLatch(1)
        val calls = AtomicInteger()
        lateinit var original: Thread
        val worker = DecoderThread("DecoderTest") {
            if (calls.incrementAndGet() == 1) {
                original = Thread.currentThread()
                first.countDown()
                finish.await(3, TimeUnit.SECONDS)
            } else resumed.countDown()
        }
        worker.start()
        assertTrue(first.await(2, TimeUnit.SECONDS))
        repeat(5) { worker.start() }
        finish.countDown()
        assertTrue(resumed.await(2, TimeUnit.SECONDS))
        original.join(2000)
        assertFalse(original.isAlive)
        assertEquals(2, calls.get())
    }

    @Test fun pausedImageDecodersDoNotRequestPcmAndFt8Restarts() {
        SessionDecoders().use { session ->
            session.tune(DemodulationMode.USB, 14_074_000)
            session.select(DecoderSelection.Fax)
            assertFalse(session.needsInputPcm())
            session.fax.enable(true)
            assertTrue(session.needsInputPcm())
            session.fax.enable(false)
            assertFalse(session.needsInputPcm())
            session.select(DecoderSelection.Sstv)
            assertFalse(session.needsInputPcm())
            session.sstv.enable(true)
            assertTrue(session.needsInputPcm())
            session.sstv.enable(false)
            assertFalse(session.needsInputPcm())
            session.select(DecoderSelection.Ft8)
            repeat(30) {
                session.stop()
                assertFalse(session.needsInputPcm())
                session.tune(DemodulationMode.USB, 14_074_000)
            }
            session.offer(ShortArray(12000), 12000, 12000, 1)
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (session.ftxInformation().collectedSeconds == 0 && System.nanoTime() < end) Thread.sleep(5)
            assertEquals(1, session.ftxInformation().collectedSeconds)
        }
    }
}
