package com.example.sdr

import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.sources.websdr.WebSdrReceiver
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerGroupsTest {
    private val servers = listOf("a", "b", "c", "d").map {
        WebSdrReceiver("https://$it", it, "", 0f, 0f, null, emptyList())
    }

    @Test fun favoritesAreFirstAndPreserveDirectoryOrder() {
        val groups = ServerGroups(servers, setOf("https://d", "https://missing", "https://b"))
        assertEquals(listOf("b", "d"), groups.favorites.map { it.name })
        assertEquals(listOf("b", "d", "a", "c"), groups.ordered.map { it.name })
    }

    @Test fun emptySelectionKeepsDirectory() {
        val groups = ServerGroups(servers, emptySet())
        assertEquals(servers, groups.ordered)
        assertEquals(0, groups.favorites.size)
    }
}
