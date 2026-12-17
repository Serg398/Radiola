package com.example.sdr.receiver

import com.example.sdr.DemodulationMode

internal data class BandTuning(val hz: Long, val mode: DemodulationMode)

internal enum class LocalBand(val range: LongRange, val defaultMode: DemodulationMode) {
    M80(3_500_000L..3_800_000L, DemodulationMode.LSB),
    M40(7_000_000L..7_200_000L, DemodulationMode.LSB),
    M20(14_000_000L..14_350_000L, DemodulationMode.USB),
    CB(26_965_000L..27_405_000L, DemodulationMode.AM),
    M10(28_000_000L..29_700_000L, DemodulationMode.USB),
    FM(87_500_000L..108_000_000L, DemodulationMode.WFM),
    AIR(118_000_000L..137_000_000L, DemodulationMode.AM),
    M2(144_000_000L..146_000_000L, DemodulationMode.NFM),
    MARINE(156_000_000L..162_000_000L, DemodulationMode.NFM),
    CM70(430_000_000L..440_000_000L, DemodulationMode.NFM),
    PMR(446_000_000L..446_200_000L, DemodulationMode.NFM),
    ISM(868_000_000L..870_000_000L, DemodulationMode.NFM);

    fun restore(hz: Long, mode: String?): BandTuning {
        val savedMode = DemodulationMode.entries.firstOrNull { it.name == mode }
        return if (hz in range && savedMode != null) BandTuning(hz, savedMode)
        else BandTuning((range.first + range.last) / 2, defaultMode)
    }

    companion object {
        fun at(hz: Long) = entries.firstOrNull { hz in it.range }
    }
}
