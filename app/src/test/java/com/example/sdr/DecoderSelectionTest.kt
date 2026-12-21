package com.example.sdr

import com.example.sdr.decoders.DecoderSelection
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.openwebrx.OpenWebRxMode
import org.junit.Assert.*
import org.junit.Test

class DecoderSelectionTest {
    @Test fun onlyIqSourcesOfferRadioDecoders() {
        for (source in ReceiverSource.entries) {
            val expected = listOf("FT8", "FT4", "FAX", "SSTV")
            val iq = buildList {
                if (DecoderSelection.DMR_ENABLED) add("DMR")
                addAll(listOf("LoRa", "MeshCore", "Meshtastic"))
            }
            assertEquals(if (source.online) expected else expected + iq,
                DecoderSelection.forSource(source).map { it.label })
        }
    }

    @Test fun modulationFollowsServerCapabilities() {
        val fm = setOf(DemodulationMode.NFM)
        assertNull(DecoderSelection.Fax.transport(DemodulationMode.AM, fm))
        assertNull(DecoderSelection.Ft4.transport(DemodulationMode.AM, fm))
        assertEquals(DemodulationMode.NFM, DecoderSelection.Sstv.transport(DemodulationMode.USB, fm))
        assertEquals(DemodulationMode.LSB, DecoderSelection.Sstv.transport(DemodulationMode.LSB, null))
        assertEquals(DemodulationMode.USB, DecoderSelection.Ft8.transport(DemodulationMode.AM, null))
        assertEquals(DemodulationMode.NFM, DecoderSelection.Dmr.transport(DemodulationMode.AM, null))
    }

    @Test fun bandwidthMatchesAudioTransportAndPreservesDmrFilter() {
        assertEquals(3000, DecoderSelection.Ft4.bandwidth(DemodulationMode.USB))
        assertEquals(12000, DecoderSelection.Sstv.bandwidth(DemodulationMode.NFM))
        assertNull(DecoderSelection.Dmr.bandwidth(DemodulationMode.NFM))
    }

    @Test fun oldServerDecodersNeverBecomeModulations() {
        for (id in listOf("dmr", "adsb", "sstv", "ft8", "empty", "unknown"))
            assertNull(OpenWebRxMode.audioMode(id))
        assertEquals(DemodulationMode.AM, OpenWebRxMode.audioMode("sam"))
        assertEquals(DemodulationMode.NFM, OpenWebRxMode.audioMode("fm"))
        assertNull(DecoderSelection.legacyAudio("dmr"))
        assertNull(DecoderSelection.legacyAudio("adsb"))
        assertEquals(DecoderSelection.Sstv, DecoderSelection.legacyAudio("sstv"))
        assertEquals(DecoderSelection.Fax, DecoderSelection.legacyAudio("wefax"))
        assertEquals(DecoderSelection.Ft4, DecoderSelection.legacyAudio("FT4"))
    }

    @Test fun displayBandwidthFollowsActiveIqDecoderOnly() {
        val auto = com.example.sdr.decoders.LoraProfile()
        val nfm = DemodulationMode.NFM
        assertEquals(500000, DecoderSelection.LoRa.displayBandwidth(nfm, 9000, auto))
        assertEquals(125000, DecoderSelection.LoRa.displayBandwidth(nfm, 9000, auto.copy(bandwidth = 125000)))
        assertEquals(62500, DecoderSelection.MeshCore.displayBandwidth(nfm, 9000, auto))
        assertEquals(250000, DecoderSelection.Meshtastic.displayBandwidth(nfm, 9000, auto))
        assertEquals(nfm.bandwidthHz, DecoderSelection.Dmr.displayBandwidth(nfm, 9000, auto))
        assertEquals(9000, DecoderSelection.None.displayBandwidth(nfm, 9000, auto))
        assertEquals(3000, DecoderSelection.LoRa.displayBandwidth(DemodulationMode.USB, 3000, auto))
    }
}
