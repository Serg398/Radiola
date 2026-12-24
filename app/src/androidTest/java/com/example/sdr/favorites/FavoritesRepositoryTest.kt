package com.example.sdr.favorites

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.DemodulationMode
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.receiver.ReceiverSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoritesRepositoryTest {
    @Test fun upgradesLegacyDecoderFieldsAndKeepsUnknownStations() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val storage = "favorites-migration"
        val prefs = context.getSharedPreferences(storage, 0)
        fun row(id: String) = JSONObject().put("id", id).put("name", id).put("frequency", 7074000)
            .put("mode", "USB").put("source", "WEB_SDR")
        val rows = JSONArray().put(row("plain")).put(row("8").put("ftx", "FT8"))
            .put(row("4").put("ftx", "FT4")).put(row("fax").put("serverMode", "wefax"))
            .put(row("future").put("decoder", JSONObject().put("id", "Future").put("settings", JSONObject().put("rate", 42))))
        try {
            prefs.edit().putString("collection", JSONObject().put("version", 1).put("stations", rows).toString()).commit()
            val repo = FavoritesRepository(context, storage)
            assertEquals(listOf(null, "Ft8", "Ft4", "Fax", "Future"), repo.stations.map { it.decoder?.id })
            assertNull(repo.stations.last().decoder?.selection)
            repo.save(repo.stations.first().copy(name = "Renamed"))
            val restored = FavoritesRepository(context, storage).stations
            assertEquals(repo.stations, restored)
            assertEquals(42, restored.last().decoder!!.toJson().getJSONObject("settings").getInt("rate"))
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun preservesProtocolIdentityDefaultBandwidthAndEditsAcrossRestart() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val storage = "favorites-test"
        context.getSharedPreferences(storage, 0).edit().clear().commit()
        try {
            val repo = FavoritesRepository(context, storage)
            val saved = FavoriteStation(name = "CW station", frequencyHz = 7_030_000,
                mode = DemodulationMode.CW, bandwidthHz = null, source = ReceiverSource.OPEN_WEB_RX,
                serverUrl = "https://example.org/", serverName = "Receiver", bandId = "sdr|80m", bandName = "80 m", serverMode = "cw")
            repo.save(saved)
            repo.save(saved.copy(name = "Renamed"))
            val reloaded = FavoritesRepository(context, storage)
            assertEquals(listOf(saved.copy(name = "Renamed")), reloaded.stations)
            val ft = saved.copy(id = "ft", mode = DemodulationMode.USB, bandwidthHz = 3000, serverMode = null, decoder = FavoriteDecoder(DecoderSelection.Ft8.name))
            reloaded.save(ft)
            assertFalse(ft.sameSettings(ft.copy(decoder = null, serverMode = "ft8")))
            assertTrue(saved.sameSettings(saved.copy(name = "Different", id = "different")))
            reloaded.delete(saved.id)
            assertEquals(listOf(ft), FavoritesRepository(context, storage).stations)
        } finally { context.getSharedPreferences(storage, 0).edit().clear().commit() }
    }
}
