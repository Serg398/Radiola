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
    val historyVersion: Long = -1,
) {
    companion object {
        // Count, playing slot, history version, 3 live slots, then optional history.
        private const val HEADER = 3
        private const val WIDTH = 8
        private const val HISTORY = HEADER + 3 * WIDTH
        fun unpack(raw: LongArray, previous: DmrInformation = DmrInformation()): DmrInformation {
            if (raw.size < HISTORY || (raw.size - HISTORY) % WIDTH != 0) return DmrInformation()
            fun read(i: Int) = DmrBurst(raw[i].toInt(), raw[i+1].toInt(), raw[i+2].toInt(),
                raw[i+3].toInt(), raw[i+4].toInt(), raw[i+5] != 0L, DmrAudio.decode(raw[i+6].toInt()), raw[i+7])
            val active = buildList {
                for (i in HEADER until HISTORY step WIDTH) if (raw[i+1] >= 0) add(read(i))
            }
            val version = raw[2]
            val history = if (version == previous.historyVersion) previous.history else {
                // IDs decrease by one per row. Retunes and clears also advance the
                // version, so a row from a previous call cannot be reused by mistake.
                val added = version - previous.historyVersion
                List((raw.size - HISTORY) / WIDTH) { index ->
                    if (added in 1L..index.toLong() && index - added < previous.history.size)
                        previous.history[index - added.toInt()]
                    else read(HISTORY + index * WIDTH)
                }
            }
            return DmrInformation(raw[0], raw[1].toInt(), active, history, version)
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

    private var previous = DmrInformation()

    @Synchronized
    fun snapshot(hz: Long): DmrInformation {
        val raw = NativeSdr.dmrSnapshot(hz, previous.historyVersion)
        return DmrInformation.unpack(raw, previous).also { previous = it }
    }
    fun clearHistory() = NativeSdr.clearDmrHistory()
}
