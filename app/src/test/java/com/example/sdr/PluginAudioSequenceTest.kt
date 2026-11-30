package com.example.sdr

import com.example.sdr.plugins.PluginAudioPacket
import com.example.sdr.plugins.PluginAudioSequence
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginAudioSequenceTest {
    @Test fun rejectsReplaysAndResetsOnGapsEpochOrFormatChanges() {
        val sequence = PluginAudioSequence()
        fun packet(epoch: Long = 1, index: Long = 0, rate: Int = 48000) = PluginAudioPacket(rate, 1, epoch, index, ShortArray(100))
        assertEquals(PluginAudioSequence.Decision.RESET, sequence.accept(packet()))
        assertEquals(PluginAudioSequence.Decision.REJECT, sequence.accept(packet()))
        assertEquals(PluginAudioSequence.Decision.ACCEPT, sequence.accept(packet(index = 100)))
        assertEquals(PluginAudioSequence.Decision.RESET, sequence.accept(packet(index = 300)))
        assertEquals(PluginAudioSequence.Decision.RESET, sequence.accept(packet(epoch = 2)))
        assertEquals(PluginAudioSequence.Decision.REJECT, sequence.accept(packet(epoch = 1, index = 400)))
        assertEquals(PluginAudioSequence.Decision.RESET, sequence.accept(packet(epoch = 2, index = 100, rate = 12000)))
        sequence.clear()
        assertEquals(PluginAudioSequence.Decision.RESET, sequence.accept(packet()))
    }
}
