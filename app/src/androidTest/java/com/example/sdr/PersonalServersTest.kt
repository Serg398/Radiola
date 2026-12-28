package com.example.sdr

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.SavedServers
import org.junit.Assert.*
import org.junit.Test

class PersonalServersTest {
    private fun isolatedContext(prefix: String): ContextWrapper {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        return object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences(prefix + name, mode)
        }.also { clear(it) }
    }

    private fun clear(context: ContextWrapper) {
        // Wait for pending apply() writes before the next test process opens these files.
        for (name in listOf("websdr", "personal_servers", "server_favorites")) {
            check(context.getSharedPreferences(name, 0).edit().clear().commit())
        }
    }

    @Test fun legacyKiwiIsImportedOnceAndKeepsItsFavorite() {
        val context = isolatedContext("kiwi_migration_test_")
        try {
            val legacy = context.getSharedPreferences("websdr", 0)
            legacy.edit().putString("kiwi_servers", "http://example.org:8073/\nhttp://example.org:8073/").apply()
            val store = SavedServers(context)
            val kiwi = store.personal.entries.single()
            assertEquals(ReceiverSource.KIWI_SDR, kiwi.source)
            assertFalse(legacy.contains("kiwi_servers"))
            store.stars(kiwi).toggle(kiwi.url)
            val restored = SavedServers(context)
            assertEquals(kiwi, restored.personal.entries.single())
            assertTrue(restored.stars(kiwi).contains(kiwi.url))
        } finally {
            clear(context)
        }
    }

    @Test fun savedHeartsSurviveWithoutDirectoriesAndDoNotDuplicatePersonalEntries() {
        val context = isolatedContext("hearts_migration_")
        try {
            val url = "https://example.org/"
            val own = InternetServer(url, "My station", "", Float.NaN, Float.NaN, null, emptyList())
            SavedServers(context).save(null, own)
            val hearts = context.getSharedPreferences("server_favorites", 0).edit()
            for (source in listOf(ReceiverSource.WEB_SDR, ReceiverSource.OPEN_WEB_RX, ReceiverSource.KIWI_SDR)) {
                hearts.putStringSet(source.storedValue, setOf(url.trimEnd('/')))
            }
            hearts.apply()
            repeat(2) {
                val restored = SavedServers(context)
                val entries = restored.personal.entries
                assertEquals(3, entries.size)
                assertEquals(own, entries.first())
                assertTrue(entries.all { restored.stars(it).contains(it.url) })
            }
        } finally {
            clear(context)
        }
    }

    @Test fun editMovesFavoriteAndDeletionPersists() {
        val context = isolatedContext("catalog_test_")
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
            restored.remove(changed)
            val afterDelete = SavedServers(context)
            assertTrue(afterDelete.personal.entries.isEmpty())
            assertFalse(afterDelete.stars(changed).contains(changed.url))
        } finally {
            clear(context)
        }
    }
}
