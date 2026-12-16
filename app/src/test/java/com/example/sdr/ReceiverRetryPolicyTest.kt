package com.example.sdr

import com.example.sdr.receiver.ReceiverRetryPolicy
import com.example.sdr.sources.rtltcp.RtlTcpBackoff
import com.example.sdr.sources.rtltcp.ListenerBackoff
import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiverRetryPolicyTest {
    @Test fun handshakesAndStalledIqDoNotResetRetryDelay() {
        val retry = RtlTcpBackoff()
        assertEquals(1000L, retry.nextDelayMs())
        repeat(15) { retry.observe(it * 500L, 0) }
        assertEquals(2000L, retry.nextDelayMs())
        repeat(15) { retry.observe(it * 500L, 1) }
        assertEquals(4000L, retry.nextDelayMs())
        repeat(11) { retry.observe(it * 500L, it + 1L) }
        assertEquals(1000L, retry.nextDelayMs())
    }


    @Test fun listenerStopsAfterThreeFailuresAndRecoversItsBudgetAfterStableUptime() {
        val retry = ListenerBackoff()
        retry.listening(0)
        assertEquals(1000L, retry.nextDelayMs(100))
        retry.listening(1100)
        assertEquals(2000L, retry.nextDelayMs(1250))
        assertEquals(4000L, retry.nextDelayMs(3300))
        assertEquals(null, retry.nextDelayMs(7350))
        retry.listening(8000)
        assertEquals(1000L, retry.nextDelayMs(38000))
    }

    @Test fun retryDelayIsBoundedAtBothEnds() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L),
            (0..6).map { ReceiverRetryPolicy.delayMs(it) })
        assertEquals(1000L, ReceiverRetryPolicy.delayMs(-1))
        assertEquals(30000L, ReceiverRetryPolicy.delayMs(Int.MAX_VALUE))
    }
}
