package com.example.sdr

import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.sources.CatalogDownload
import com.example.sdr.sources.LocalCatalog
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogDownloadTest {
    @get:Rule val folder = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private val snapshot = """{"version":2,"servers":[
        {"type":"WebSDR","url":"http://a.example","sources":["A"],"status":"online"},
        {"type":"OpenWebRX","url":"http://b.example","sources":["B"],"status":"offline"},
        {"type":"KiwiSDR","url":"http://c.example","sources":["C"],"status":"online","extApi":0}
    ]}"""

    @Test fun reloadAndRevalidate() {
        MockWebServer().use { server ->
            val url = server.url("/servers.json").toString()
            val download = CatalogDownload(folder.root, url)
            assertNull(download.cached())
            server.enqueue(MockResponse().setBody(snapshot))
            val fresh = checkNotNull(download.refresh(LocalCatalog()))
            assertNull(server.takeRequest().getHeader("If-None-Match"))
            assertEquals(listOf("a.example", "c.example"), fresh.online.map { it.name })
            assertEquals(1, fresh.hiddenKeys.size)

            val restarted = CatalogDownload(folder.root, url)
            val cached = checkNotNull(restarted.cached())
            server.enqueue(MockResponse().setResponseCode(304))
            assertSame(cached, restarted.refresh(cached))
            assertNotNull(fresh.etag)
            assertEquals(fresh.etag, server.takeRequest().getHeader("If-None-Match"))

            server.enqueue(MockResponse().setBody("""{"version":2,"servers":[]}"""))
            assertTrue(checkNotNull(restarted.refresh(cached)).online.isEmpty())
            assertTrue(checkNotNull(restarted.cached()).online.isEmpty())
        }
    }

    @Test fun failedUpdatesPreserveSnapshot() {
        MockWebServer().use { server ->
            val download = CatalogDownload(folder.root, server.url("/").toString())
            server.enqueue(MockResponse().setBody(snapshot))
            val original = checkNotNull(download.refresh(LocalCatalog()))
            for (bad in listOf(MockResponse().setResponseCode(503), MockResponse().setBody("{"),
                MockResponse().setBody("""{"version":3,"servers":[]}"""),
                MockResponse().setBody("""{"version":2,"servers":[{}]}"""))) {
                server.enqueue(bad)
                assertNull(download.refresh(original))
                assertEquals(original.etag, download.cached()?.etag)
            }
            server.shutdown()
            assertNull(download.refresh(original))
            assertEquals(original.etag, download.cached()?.etag)
        }
    }

    @Test fun liveCheck() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveCatalog") == "true")
        val download = CatalogDownload(folder.root)
        val fresh = checkNotNull(download.refresh(LocalCatalog()))
        android.util.Log.i("ServerCatalog", "Live online=" + fresh.online.size + " hidden=" + fresh.hiddenKeys.size)
        val cached = checkNotNull(download.cached())
        assertSame(cached, download.refresh(cached))
    }
}
