package com.example.sdr

import com.example.sdr.receiver.ReceiverModeOption
import com.example.sdr.ui.components.compactServerModes
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeControlTest {
    @Test fun longServerNamesUseRtlLabelsAndOrderWithoutChangingTuningIds() {
        val modes = compactServerModes(listOf(
            ReceiverModeOption("usb", "Upper Side Band"),
            ReceiverModeOption("nfm", "Narrow Frequency Modulation"),
            ReceiverModeOption("am", "Amplitude Modulation"),
            ReceiverModeOption("wfm", "Wideband FM"),
        ))
        assertEquals(listOf("AM", "WFM", "FM", "USB"), modes.map { it.label })
        assertEquals(listOf("am", "wfm", "nfm", "usb"), modes.map { it.id })
    }

    @Test fun allAdvertisedVariantsRemainDistinct() {
        val ids = listOf("am", "sam", "wfm", "fm", "nfm", "usb", "lsb", "cw")
        val modes = compactServerModes(ids.reversed().map { ReceiverModeOption(it, it) })
        assertEquals(ids, modes.map { it.id })
        assertEquals(ids.map { it.uppercase() }, modes.map { it.label })
        assertEquals(emptyList<ReceiverModeOption>(), compactServerModes(emptyList()))
    }
}
