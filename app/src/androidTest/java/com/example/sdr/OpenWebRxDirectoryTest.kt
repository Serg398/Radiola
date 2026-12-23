package com.example.sdr

import com.example.sdr.sources.OnlinePage
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.openwebrx.OpenWebRxDirectory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenWebRxDirectoryTest {
    @Test fun switchingBackSelectsSerpukhovAndManualSelectionWinsUntilLeaving() {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val runtime = (instrument.targetContext.applicationContext as RadiolaApplication).webSdr
        instrument.runOnMainSync {
            val source = runtime.source
            val receiver = runtime.openWebRxReceiver
            val page = runtime.page
            try {
                runtime.selectSource(ReceiverSource.OPEN_WEB_RX)
                val other = OpenWebRxDirectory.defaultReceiver.copy(url = "https://example.org/", name = "Other")
                runtime.select(other)
                runtime.selectPage(OnlinePage.RADIO)
                runtime.selectPage(OnlinePage.SERVERS)
                assertEquals(other, runtime.openWebRxReceiver)
                runtime.selectSource(ReceiverSource.WEB_SDR)
                runtime.selectSource(ReceiverSource.OPEN_WEB_RX)
                assertEquals(OpenWebRxDirectory.defaultReceiver, runtime.openWebRxReceiver)
                assertEquals(OnlinePage.SERVERS, runtime.page)
            } finally {
                runtime.selectSource(source)
                runtime.selectOpenWebRx(receiver)
                runtime.selectPage(page)
            }
        }
    }

    @Test fun defaultReceiverIsReadyBeforeDirectoryLoadsAndMergedOnce() {
        val site = OpenWebRxDirectory.defaultReceiver
        assertEquals("https://sdr-serpuhov.ru/", site.url)
        assertEquals(listOf(site), OpenWebRxDirectory.withDefault(emptyList()))
        val other = site.copy(url = "https://example.org/", name = "Other")
        val live = site.copy(url = site.url.trimEnd('/'), name = "Live", lat = 54.91f)
        val merged = OpenWebRxDirectory.withDefault(listOf(other, live))
        assertEquals(listOf(other, live.copy(url = site.url)), merged)
    }

    @Test fun parsesGroupedSitesAndFiltersInvalidEntries() {
        val html = """<script>var receivers = [
            {"label":"Site","url":"https://fallback.example/","location":{"coordinates":[13.3,52.4]},
             "receivers":[
                {"label":"Radio ] ;","type":"OpenWebRX","url":"https://radio.example/"},
                {"label":"Duplicate","type":"OpenWebRX","url":"https://radio.example/"},
                {"label":"Fallback","type":"OpenWebRX"},
                {"type":"KiwiSDR","url":"https://kiwi.example/"},
                {"type":"OpenWebRX","url":"javascript:alert(1)"}]},
            {"location":{"coordinates":[0,95]},"receivers":[{"type":"OpenWebRX","url":"https://invalid.example/"}]}
        ]; maliciousCode();</script>"""
        val receivers = OpenWebRxDirectory.parse(html)
        assertEquals(listOf("https://radio.example/", "https://fallback.example/"), receivers.map { it.url })
        assertEquals("Radio ] ;", receivers.first().name)
        assertEquals(52.4f, receivers.first().lat, .001f)
        assertTrue(receivers.all { it.users == null && it.bands.isEmpty() })
    }

    @Test fun rejectsMissingDirectory() {
        assertThrows(IllegalStateException::class.java) { OpenWebRxDirectory.parse("<html>Unavailable</html>") }
    }
}
