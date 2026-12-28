package com.example.sdr

import com.example.sdr.sources.OnlinePage
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalReceiverSelectionTest {
    @Test fun switchingBackKeepsManualSelectionAndRemovalClearsIt() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val runtime = (instrument.targetContext.applicationContext as RadiolaApplication).webSdr
        instrument.runOnMainSync {
            val source = runtime.source
            val receiver = runtime.openWebRxReceiver
            val page = runtime.page
            try {
                runtime.selectSource(ReceiverSource.OPEN_WEB_RX)
                val other = InternetServer("https://example.org/", "Other", "", Float.NaN, Float.NaN, null, emptyList(), ReceiverSource.OPEN_WEB_RX)
                runtime.select(other)
                runtime.selectPage(OnlinePage.RADIO)
                runtime.selectPage(OnlinePage.SERVERS)
                assertEquals(other, runtime.openWebRxReceiver)
                runtime.selectSource(ReceiverSource.WEB_SDR)
                runtime.selectSource(ReceiverSource.OPEN_WEB_RX)
                assertEquals(other, runtime.openWebRxReceiver)
                runtime.forgetServer(other)
                assertNull(runtime.selectedUrl)
                assertEquals(OnlinePage.SERVERS, runtime.page)
            } finally {
                runtime.selectSource(source)
                runtime.selectOpenWebRx(receiver)
                runtime.selectPage(page)
            }
        }
    }
}
