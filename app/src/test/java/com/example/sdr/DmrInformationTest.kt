package com.example.sdr

import com.example.sdr.decoders.dmr.DmrAudio
import com.example.sdr.decoders.dmr.DmrInformation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DmrInformationTest {
    @Test fun playbackDecisionBelongsToEachBurst() {
        val raw = longArrayOf(
            15, 2, 4,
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

    @Test fun historyIsReusedUntilUpdatedAndCleared() {
        val header = LongArray(27)
        for (slot in 0..2) header[4 + slot * 8] = -1
        header[2] = 9
        val row = longArrayOf(1, 16, 10, 123, 456, 1, 4, 90)
        val first = DmrInformation.unpack(header + row)
        header[0] = 11
        val same = DmrInformation.unpack(header, first)
        assertSame(first.history, same.history)
        assertEquals(11L, same.frames)
        header[2]++
        val next = DmrInformation.unpack(header + row + row, same)
        assertSame(first.history.single(), next.history[1])
        header[2]++
        assertTrue(DmrInformation.unpack(header, next).history.isEmpty())
        assertTrue(DmrInformation.unpack(longArrayOf(), next).history.isEmpty())
    }
}
