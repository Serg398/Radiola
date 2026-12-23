package com.example.sdr

import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.sources.websdr.WebSdrReceiver
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.serverAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerGroupsTest {
    private val servers = listOf("a", "b", "c", "d").map {
        WebSdrReceiver("https://$it", it, "", 0f, 0f, null, emptyList())
    }

    @Test fun favoritesAreFirstAndPreserveDirectoryOrder() {
        val groups = ServerGroups(servers, setOf(servers[3].key, "missing", servers[1].key))
        assertEquals(listOf("b", "d"), groups.favorites.map { it.name })
        assertEquals(listOf("b", "d", "a", "c"), groups.ordered.map { it.name })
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
}
