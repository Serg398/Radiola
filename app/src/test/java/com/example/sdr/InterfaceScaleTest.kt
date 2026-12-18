package com.example.sdr

import com.example.sdr.ui.theme.interfaceScale
import com.example.sdr.ui.theme.maxScalePercent
import com.example.sdr.platform.interfaceScalePercentages
import org.junit.Assert.assertEquals
import org.junit.Test

class InterfaceScaleTest {
    @Test fun manualScaleIsAbsoluteAndDoesNotCompoundWithAuto() {
        for (percent in interfaceScalePercentages) {
            for (width in listOf(0f, 960f, 1280f)) {
                assertEquals(percent / 100f, interfaceScale(width, percent), 0f)
            }
        }
        assertEquals(.8f, interfaceScale(640f, 80), 0f)
    }

    @Test fun manualScaleLeavesSpaceForTheFrequencyOnNarrowWindows() {
        assertEquals(75, maxScalePercent(560f))
        assertEquals(80, maxScalePercent(640f))
        assertEquals(95, maxScalePercent(1920f / 2.625f))
        assertEquals(120, maxScalePercent(941f))
        assertEquals(125, maxScalePercent(960f))
        assertEquals(.8f, interfaceScale(640f, 125), 0f)
        assertEquals(1.25f, interfaceScale(960f, 125), 0f)
    }

    @Test fun returningToAutoUsesTheCurrentWindowWidth() {
        assertEquals(.75f, interfaceScale(640f, 75), 0f)
        assertEquals(640f / 840f, interfaceScale(640f, null), 0f)
        assertEquals(1f, interfaceScale(1280f, null), 0f)
    }

    @Test fun compactWindowsFitTheReceiverWidth() {
        for (width in listOf(640f, 1920f / 2.625f, 800f)) {
            assertEquals(840f, width / interfaceScale(width), .01f)
        }
    }

    @Test fun neverShrinksBelowThreeQuarters() {
        assertEquals(.75f, interfaceScale(560f), 0f)
        assertEquals(.75f, interfaceScale(630f), 0f)
    }

    @Test fun wideOrUnmeasuredWindowsKeepSystemDensity() {
        for (width in listOf(0f, 840f, 941f, 1280f)) {
            assertEquals(1f, interfaceScale(width), 0f)
        }
    }
}
