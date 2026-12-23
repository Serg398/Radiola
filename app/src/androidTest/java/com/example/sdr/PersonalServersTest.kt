package com.example.sdr

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.SavedServers
import org.junit.Assert.*
import org.junit.Test

class PersonalServersTest {
    @Test fun editMovesFavoriteAndDeletionPersists() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "catalog_test_"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences(prefix + name, mode)
        }
        val original = InternetServer("https://example.org/", "Mine", "", Float.NaN, Float.NaN, null, emptyList())
        val changed = original.copy(name = "New", source = ReceiverSource.OPEN_WEB_RX)
        try {
            val store = SavedServers(context)
            store.save(null, original)
            store.stars(original).toggle(original.url)
            store.save(original, changed)
            val restored = SavedServers(context)
            assertEquals(listOf(changed), restored.personal.entries)
            assertFalse(restored.stars(original).contains(original.url))
            assertTrue(restored.stars(changed).contains(changed.url))
            restored.remove(changed, stillListed = false)
            val afterDelete = SavedServers(context)
            assertTrue(afterDelete.personal.entries.isEmpty())
            assertFalse(afterDelete.stars(changed).contains(changed.url))
        } finally {
            target.deleteSharedPreferences(prefix + "personal_servers")
            target.deleteSharedPreferences(prefix + "server_favorites")
        }
    }
}
