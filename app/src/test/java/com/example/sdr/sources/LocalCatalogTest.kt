package com.example.sdr.sources

import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.ui.map.ServerFilter
import com.example.sdr.ui.map.serverFilters
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalCatalogTest {
    @Test fun personalEntriesRemainIndependentOfPublicStatusAndNames() {
        val saved = InternetServer("https://rx.example/", "Saved", "", 0f, 0f, null, emptyList())
        val personal = listOf(saved, saved.copy(url = "https://personal.example/"))
        val public = saved.copy(name = "Public", users = 2)
        for (catalog in listOf(LocalCatalog(hiddenKeys = setOf(saved.key)), LocalCatalog(online = listOf(public)))) {
            val views = serverFilters(ServerGroups(catalog.online, emptySet()), personal)
            assertEquals(personal, views[ServerFilter.PERSONAL])
            assertEquals(catalog.online, views[ServerFilter.ALL])
            assertEquals(catalog.online, views[ServerFilter.WEB_SDR])
        }
    }
}
