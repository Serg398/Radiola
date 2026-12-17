package com.example.sdr

import com.example.sdr.decoders.dmr.DmrAudio
import com.example.sdr.decoders.dmr.DmrInformation
import org.junit.Assert.assertEquals
import org.junit.Test

class DmrInformationTest {
    @Test fun playbackDecisionBelongsToEachBurst() {
        val raw = longArrayOf(
            15, 2,
            0, -1, -1, 0, 0, 0, 0, 0,
            1, 16, 10, 123, 456, 1, 3, 100,
            2, 16, 10, 321, 456, 1, 4, 100,
            1, 16, 10, 123, 456, 1, 4, 90,
            2, 16, 10, 0, 0, 0, 2, 80,
            1, 16, 10, 123, 456, 1, 1, 70,
            1, 9, 10, 0, 0, 0, 0, 60,
        )
        val state = DmrInformation.unpack(raw)
        assertEquals(listOf(DmrAudio.OTHER_SLOT, DmrAudio.PLAYING), state.active.map { it.audio })
        assertEquals(
            listOf(DmrAudio.PLAYING, DmrAudio.UNKNOWN, DmrAudio.ENCRYPTED, DmrAudio.NONE),
            state.history.map { it.audio },
        )
        assertEquals(DmrAudio.UNKNOWN, DmrAudio.decode(99))
    }
}
