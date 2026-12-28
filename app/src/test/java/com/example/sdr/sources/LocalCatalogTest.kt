package com.example.sdr.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalCatalogTest {
    @Test fun offlineFavoriteCannotReappearThroughPersonalEntries() {
        val saved = InternetServer("https://rx.example/", "Saved", "", 0f, 0f, null, emptyList())
        val own = saved.copy(url = "https://personal.example/")
        val entries = listOf(saved, own)
        val offline = LocalCatalog(hiddenKeys = setOf(saved.key))
        assertEquals(listOf(own), offline.visiblePersonal(entries))

        val restored = LocalCatalog(online = listOf(saved))
        assertEquals(entries, mergeServers(restored.online, restored.visiblePersonal(entries)))
    }
}
