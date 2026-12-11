package com.example.sdr

import com.example.sdr.audio.WebSdrPcmQueue
import org.junit.Assert.*
import org.junit.Test

class WebSdrPcmQueueTest {
    @Test fun smallOverflowDropsOnlyExcessSamplesAndKeepsTheRestOfThePacket() {
        val queue = WebSdrPcmQueue(200)
        queue.offer(WebSdrPcmQueue.Block(12000, ShortArray(1200) { 1 }, -90f))
        queue.offer(WebSdrPcmQueue.Block(12000, ShortArray(1440) { 2 }, -40f))
        assertEquals(200, queue.milliseconds())
        assertEquals(20L, queue.droppedUs / 1000)
        val old = queue.poll()!!
        assertEquals(960, old.samples.size)
        assertEquals(-90f, old.signalDbm)
        assertTrue(old.samples.all { it == 1.toShort() })
        assertEquals(1440, queue.poll()!!.samples.size)
    }

    @Test fun oversizedPacketRetainsOnlyNewestAudioAtEachServerRate() {
        for (rate in listOf(4000, 8000, 12000, 48000)) {
            val queue = WebSdrPcmQueue(200)
            val input = ShortArray(rate) { it.toShort() }
            queue.offer(WebSdrPcmQueue.Block(rate, input, -42f))
            assertEquals(200, queue.milliseconds())
            assertEquals(800_000L, queue.droppedUs)
            val block = queue.poll()!!
            assertEquals(rate, block.rate)
            assertEquals(-42f, block.signalDbm)
            assertArrayEquals(input.copyOfRange(rate * 4 / 5, rate), block.samples)
            assertEquals(0, queue.milliseconds())
        }
    }

    @Test fun largePacketEvictsOlderPacketsAndOwnsItsTrimmedBuffer() {
        val queue = WebSdrPcmQueue(200)
        queue.offer(WebSdrPcmQueue.Block(8000, ShortArray(800) { 1 }, -90f))
        val input = ShortArray(12000) { 9 }
        queue.offer(WebSdrPcmQueue.Block(12000, input, -40f))
        input.fill(0)
        assertEquals(200, queue.milliseconds())
        assertEquals(900_000L, queue.droppedUs)
        val retained = queue.poll()!!
        assertEquals(-40f, retained.signalDbm)
        assertTrue(retained.samples.all { it == 9.toShort() })
        assertNull(queue.poll())
    }

    @Test fun fractionalSampleBudgetNeverExceedsDurationLimit() {
        val queue = WebSdrPcmQueue(17)
        queue.offer(WebSdrPcmQueue.Block(11025, ShortArray(11025)))
        assertTrue(queue.milliseconds() <= 17)
        assertEquals(187, queue.poll()!!.samples.size)
        queue.offer(WebSdrPcmQueue.Block(11025, ShortArray(0)))
        assertNull(queue.poll())
    }
}
