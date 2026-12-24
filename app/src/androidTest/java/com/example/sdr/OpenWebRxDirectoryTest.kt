package com.example.sdr

import com.example.sdr.sources.OnlinePage
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.SdrListDirectory
import com.example.sdr.sources.SdrListStore
import java.io.File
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
                val other = SdrListDirectory.defaultReceiver.copy(url = "https://example.org/", name = "Other")
                runtime.select(other)
                runtime.selectPage(OnlinePage.RADIO)
                runtime.selectPage(OnlinePage.SERVERS)
                assertEquals(other, runtime.openWebRxReceiver)
                runtime.selectSource(ReceiverSource.WEB_SDR)
                runtime.selectSource(ReceiverSource.OPEN_WEB_RX)
                assertEquals(SdrListDirectory.defaultReceiver, runtime.openWebRxReceiver)
                assertEquals(OnlinePage.SERVERS, runtime.page)
            } finally {
                runtime.selectSource(source)
                runtime.selectOpenWebRx(receiver)
                runtime.selectPage(page)
            }
        }
    }

    @Test fun defaultReceiverIsReadyBeforeDirectoryLoadsAndMergedOnce() {
        val site = SdrListDirectory.defaultReceiver
        assertEquals("https://sdr-serpuhov.ru/", site.url)
        assertEquals(listOf(site), SdrListDirectory.withDefault(emptyList()))
        val other = site.copy(url = "https://example.org/", name = "Other")
        val live = site.copy(url = site.url.trimEnd('/'), name = "Live", lat = 54.91f)
        val merged = SdrListDirectory.withDefault(listOf(other, live))
        assertEquals(listOf(other, live.copy(url = site.url)), merged)
    }

    private val directory = """{"receivers":[
        {"software":"OpenWebRX","is_active":true,"url":"https://radio.example/","name":"Radio","grid_locator":"jo20aa","users":7},
        {"software":"OpenWebRX","is_active":true,"url":"https://radio.example","grid_locator":"JO20"},
        {"software":"WebSDR","is_active":true,"url":"https://web.example/","grid_locator":"JO20"},
        {"software":"KiwiSDR","is_active":true,"url":"https://kiwi.example","users":3,"max_users":8},
        {"software":"OpenWebRX","is_active":false,"url":"https://offline.example/","grid_locator":"JO20"},
        {"software":"OpenWebRX","is_active":true,"url":"javascript:alert(1)","grid_locator":"JO20"},
        {"software":"OpenWebRX","is_active":true,"url":"https://invalid.example/","grid_locator":"UNSET"}
    ]}"""

    @Test fun parsesActiveOpenWebRxAndConvertsLocator() {
        val servers = SdrListDirectory.parse(directory)
        val kiwi = servers.single { it.source == ReceiverSource.KIWI_SDR }
        assertEquals("3/8", kiwi.occupancy)
        assertFalse(kiwi.located)
        val site = servers.single { it.source == ReceiverSource.OPEN_WEB_RX }
        assertEquals("https://radio.example/", site.url)
        assertEquals("Radio", site.name)
        assertEquals("JO20AA", site.location)
        assertEquals(50.02083f, site.lat, .0001f)
        assertEquals(4.04167f, site.lon, .0001f)
        assertEquals(7, site.users)
        assertEquals(ReceiverSource.OPEN_WEB_RX, site.source)
    }

    @Test fun cacheSurvivesRestartAndInvalidUpdates() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("owrx", ".json", dir)
        try {
            val store = SdrListStore(file)
            file.writeText("broken")
            assertNull(store.cached())
            val saved = store.save(directory)
            assertEquals(3, saved.receivers.size)
            assertThrows(org.json.JSONException::class.java) { store.save(directory.take(35)) }
            assertThrows(IllegalArgumentException::class.java) { store.save("""{"receivers":[]}""") }
            val cached = requireNotNull(SdrListStore(file).cached())
            assertEquals(saved.receivers, cached.receivers)
            assertEquals(file.lastModified(), cached.updatedAt)
        } finally {
            file.delete()
        }
    }

    @Test fun oldCacheWorksOfflineUntilAValidUpdateReplacesIt() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val old = File.createTempFile("legacy", ".json", dir)
        val current = File(old.path + ".new")
        try {
            old.writeText(directory)
            val store = SdrListStore(current, old)
            val result = requireNotNull(store.cached())
            assertEquals(old.lastModified(), result.updatedAt)
            assertTrue(result.receivers.any { it.source == ReceiverSource.KIWI_SDR })
            assertThrows(IllegalArgumentException::class.java) { store.save("""{"receivers":[]}""") }
            assertTrue(old.exists())
            store.save(directory)
            assertFalse(old.exists())
            assertEquals(result.receivers, store.cached()?.receivers)
        } finally {
            old.delete()
            current.delete()
        }
    }

    @Test fun rejectsMissingDirectory() {
        assertThrows(org.json.JSONException::class.java) { SdrListDirectory.parse("<html>Unavailable</html>") }
    }
}
