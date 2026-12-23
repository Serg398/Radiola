package com.example.sdr

import com.example.sdr.sources.OnlinePage
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.decoders.ftx.FtxMode
import com.example.sdr.decoders.LoraProfile
import com.example.sdr.favorites.FavoritesRepository
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.receiver.ReceiverViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReceiverPresentationTest {
    @Test fun favoritesRestoreDecoderAndProfileAtSameFrequency() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[ReceiverViewModel::class.java]
                val receiver = model.presentation
                val original = receiver.state
                val runtime = (activity.application as RadiolaApplication).receiver
                val widths = runtime.bandwidths.toMap()
                val storage = "decoder-roundtrip"
                val prefs = activity.getSharedPreferences(storage, 0)
                prefs.edit().clear().commit()
                try {
                    model.online.selectSource(ReceiverSource.USB)
                    val controls = receiver.decoders
                    val repo = FavoritesRepository(activity, storage)
                    receiver.changeMode(DemodulationMode.USB)
                    val plain = receiver.favoriteSnapshot(false)!!
                    for (decoder in DecoderSelection.forSource(ReceiverSource.USB)) {
                        assertTrue(receiver.selectDecoder(decoder))
                        when (decoder) {
                            DecoderSelection.Sstv -> controls.sstv.selectMode("Martin 1")
                            DecoderSelection.Fax -> controls.fax.format(90, 288)
                            DecoderSelection.LoRa -> controls.configureLora(LoraProfile(9, 125000, 0x45))
                            else -> Unit
                        }
                        val station = receiver.favoriteSnapshot(false)!!.copy(id = decoder.name, name = decoder.label)
                        assertEquals(decoder.label, station.modeLabel)
                        assertFalse(plain.sameSettings(station))
                        repo.save(station)
                    }
                    controls.sstv.selectMode("Auto")
                    controls.fax.format(120, 576)
                    controls.configureLora(LoraProfile())
                    val saved = FavoritesRepository(activity, storage).stations
                    assertEquals(DecoderSelection.forSource(ReceiverSource.USB).size, saved.size)
                    for (station in saved) {
                        var ready = false
                        receiver.activateFavorite(station) { ready = true }
                        assertTrue(receiver.favoriteError, ready)
                        assertEquals(station.decoder!!.selection, receiver.activeDecoder)
                        assertTrue(station.name, station.sameSettings(receiver.favoriteSnapshot(false)!!))
                    }
                    receiver.activateFavorite(plain) {}
                    assertEquals(DecoderSelection.None, receiver.activeDecoder)
                } finally {
                    prefs.edit().clear().commit()
                    receiver.changeMode(original.mode)
                    for (mode in DemodulationMode.entries) {
                        if (runtime.bandwidths[mode] != widths[mode]) runtime.setBandwidth(mode, widths[mode])
                    }
                    model.online.selectSource(original.source)
                }
            }
        }
    }

    @Test fun tuningAndDecoderSelectionSurviveActivityRecreation() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var first: ReceiverViewModel? = null
        var oldSource = ReceiverSource.USB
        var oldFrequency = 0L
        var oldMode = DemodulationMode.AM
        var oldPage = OnlinePage.RADIO
        var oldUsbBandwidth: Int? = null
        try {
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[ReceiverViewModel::class.java]
                first = model; oldSource = model.online.source
                oldPage = model.online.page
                oldUsbBandwidth = (activity.application as RadiolaApplication).receiver.bandwidths[DemodulationMode.USB]
                oldFrequency = model.frequencyHz; oldMode = model.demodulationMode
                model.online.selectSource(ReceiverSource.USB)
                assertTrue(model.presentation.selectDecoder(DecoderSelection.Ft8))
                model.requestFrequency(7_074_125)
                model.presentation.step(1_000)
                assertEquals(7_075_125L, model.presentation.state.frequencyHz)
                assertEquals(7_075_125L, model.parseFrequency())
                assertEquals(3000, model.presentation.state.bandwidthHz)
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[ReceiverViewModel::class.java]
                assertSame(first, model)
                assertEquals(FtxMode.FT8, model.presentation.ftxMode)
                assertEquals(7_075_125L, model.frequencyHz)
                model.presentation.changeMode(DemodulationMode.CW)
                assertNull(model.presentation.ftxMode)
                assertEquals(DemodulationMode.CW, model.presentation.state.mode)
            }
        } finally {
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[ReceiverViewModel::class.java]
                model.presentation.changeMode(oldMode)
                model.requestFrequency(oldFrequency)
                (activity.application as RadiolaApplication).receiver.setBandwidth(DemodulationMode.USB, oldUsbBandwidth)
                model.online.selectSource(oldSource)
                model.online.selectPage(oldPage)
            }
            scenario.close()
        }
    }
}
