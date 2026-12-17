package com.example.sdr.decoders.dmr

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.NativeSdr

// Explicit values match dmr::Audio in decoder.h.
internal enum class DmrAudio {
    NONE, ENCRYPTED, UNKNOWN, OTHER_SLOT, PLAYING;

    companion object {
        fun decode(code: Int) = when (code) {
            0 -> NONE
            1 -> ENCRYPTED
            2 -> UNKNOWN
            3 -> OTHER_SLOT
            4 -> PLAYING
            else -> UNKNOWN
        }
    }
}

internal data class DmrBurst(
    val slot: Int,
    val type: Int,
    val colorCode: Int,
    val source: Int,
    val destination: Int,
    val group: Boolean,
    val audio: DmrAudio,
    val timeMs: Long,
)

internal data class DmrInformation(
    val frames: Long = 0,
    val playing: Int = -1,
    val active: List<DmrBurst> = emptyList(),
    val history: List<DmrBurst> = emptyList(),
) {
    companion object {
        // Native snapshot: count, playing slot, 3 live records, then up to 24 events.
        private const val WIDTH = 8
        fun unpack(raw: LongArray): DmrInformation {
            if (raw.size < 2 + WIDTH * 3 || (raw.size - 2) % WIDTH != 0) return DmrInformation()
            fun read(i: Int) = DmrBurst(raw[i].toInt(), raw[i+1].toInt(), raw[i+2].toInt(),
                raw[i+3].toInt(), raw[i+4].toInt(), raw[i+5] != 0L, DmrAudio.decode(raw[i+6].toInt()), raw[i+7])
            val historyStart = 2 + 3 * WIDTH
            val active = (2 until historyStart step WIDTH).filter { raw[it+1] >= 0 }.map(::read)
            return DmrInformation(raw[0], raw[1].toInt(), active, (historyStart until raw.size step WIDTH).map(::read))
        }
    }
}

internal class DmrController {
    var selectedSlot by mutableIntStateOf(0)
        private set

    fun enable(enabled: Boolean) {
        if (enabled) NativeSdr.selectDmrSlot(selectedSlot)
        NativeSdr.enableDmr(enabled)
    }

    fun selectSlot(slot: Int) {
        require(slot in 0..2)
        selectedSlot = slot
        NativeSdr.selectDmrSlot(slot)
    }

    fun snapshot(hz: Long) = DmrInformation.unpack(NativeSdr.dmrSnapshot(hz))
    fun clearHistory() = NativeSdr.clearDmrHistory()
}
