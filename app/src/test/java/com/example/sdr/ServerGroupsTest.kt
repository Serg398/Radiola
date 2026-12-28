package com.example.sdr

import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.ui.map.ServerFilter
import com.example.sdr.ui.map.serverFilters
import com.example.sdr.ui.map.serverSites
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.receiverBase
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.serverAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerGroupsTest {
    private val servers = listOf("a", "b", "c", "d").map {
        InternetServer("https://$it", it, "", 0f, 0f, null, emptyList())
    }

    @Test fun favoritesAreFirstAndPreserveDirectoryOrder() {
        val groups = ServerGroups(servers, setOf(servers[3].key, "missing", servers[1].key))
        assertEquals(listOf("b", "d"), groups.favorites.map { it.name })
        assertEquals(listOf("b", "d", "a", "c"), groups.ordered.map { it.name })
    }

    @Test fun mapFiltersKeepFavoritesFirstAndGroupOnlyVisibleServers() {
        val kiwi = servers[0].copy(source = ReceiverSource.KIWI_SDR)
        val rx = servers[1].copy(source = ReceiverSource.OPEN_WEB_RX)
        val own = servers[2].copy(lat = Float.NaN)
        val groups = ServerGroups(listOf(rx, own, kiwi), setOf(kiwi.key))
        val views = serverFilters(groups)
        assertEquals(listOf(kiwi, rx), serverSites(views.getValue(ServerFilter.ALL)).single())
        assertEquals(listOf(kiwi), views[ServerFilter.FAVORITES])
        assertEquals(listOf(kiwi), views[ServerFilter.KIWI_SDR])
        assertEquals(listOf(rx), views[ServerFilter.OPEN_WEB_RX])
        assertEquals(listOf(own), views[ServerFilter.WEB_SDR])
        assertEquals(0, serverSites(views.getValue(ServerFilter.WEB_SDR)).size)
    }

    @Test fun emptySelectionKeepsDirectory() {
        val groups = ServerGroups(servers, emptySet())
        assertEquals(servers, groups.ordered)
        assertEquals(0, groups.favorites.size)
    }

    @Test fun equalUrlsDoNotShareFavoritesAcrossProtocols() {
        val web = servers.first()
        val rx = web.copy(source = ReceiverSource.OPEN_WEB_RX)
        val groups = ServerGroups(listOf(web, rx), setOf(rx.key))
        assertEquals(listOf(rx), groups.favorites)
        assertEquals(listOf(rx, web), groups.ordered)
    }

    @Test fun normalizeUserAddress() {
        assertEquals("http://192.168.1.2:8073/", serverAddress("192.168.1.2:8073")?.toString())
        assertEquals("https://example.org/rx/", serverAddress("https://example.org/rx/?f=7100#x")?.toString())
        assertEquals(null, serverAddress("https://login:password@example.org"))
        assertEquals(null, serverAddress("file:///tmp/test"))
    }

    @Test fun prefixAndPageResolveProtocolEndpoints() {
        for (path in listOf("/radio/rx", "/radio/rx/", "/radio/rx/index.html?f=1")) {
            val base = requireNotNull(serverAddress("https://example.org$path")).receiverBase()
            assertEquals("/radio/rx/ws/", base.resolve("ws/")?.encodedPath)
            assertEquals("/radio/rx/tmp/bandinfo.js", base.resolve("tmp/bandinfo.js")?.encodedPath)
        }
    }
}
