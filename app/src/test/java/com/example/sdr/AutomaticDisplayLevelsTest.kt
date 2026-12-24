package com.example.sdr

import com.example.sdr.ui.receiver.AutomaticDisplayLevels
import com.example.sdr.ui.receiver.DisplayLevels
import com.example.sdr.receiver.WaterfallHistory
import org.junit.Assert.*
import org.junit.Test

class AutomaticDisplayLevelsTest {
    private fun frame(bins: FloatArray, session: Long = 1) = SpectrumFrame(bins, 1_000_000, 1, sessionId = session, spanHz = 100_000)

    @Test fun aNewBandStartsAtItsOwnLevelsEvenWithinOneDisplayInterval() {
        val controller = AutomaticDisplayLevels()
        val weak = frame(FloatArray(1024) { -120f })
        val strong = frame(FloatArray(1024) { -70f })
        controller.update(weak, 1_000_000.0, 100_000, 1000)
        val distant = strong.copy(centerFrequencyHz = 7_100_000)
        assertEquals(-73f, controller.update(distant, 7_100_000.0, 100_000, 1001)!!.waterfall.low, .001f)
        controller.reset()
        assertNull(controller.levels)
        val sameCenter = weak.copy(centerFrequencyHz = 7_100_000)
        assertEquals(-123f, controller.update(sameCenter, 7_100_000.0, 100_000, 1002)!!.waterfall.low, .001f)
    }

    @Test fun manualLevelsFreezeUntilNewSessionOrAutomaticResumes() {
        val controller = AutomaticDisplayLevels()
        val weak = frame(FloatArray(1024) { -120f })
        val strong = frame(FloatArray(1024) { -70f }).copy(centerFrequencyHz = 7_100_000)
        val initial = controller.update(weak, 1_000_000.0, 100_000, 1000)!!
        assertSame(initial, controller.update(strong, 7_100_000.0, 100_000, 2000, automatic = false))
        val next = controller.update(strong.copy(sessionId = 2), 7_100_000.0, 100_000, 2100, automatic = false)!!
        assertEquals(-73f, next.waterfall.low, .001f)
        assertEquals(-82f, next.spectrum.low, .001f)
        val changed = weak.copy(centerFrequencyHz = 7_100_000, sessionId = 2)
        assertSame(next, controller.update(changed, 7_100_000.0, 100_000, 2200, automatic = false))
        assertNotEquals(next, controller.update(changed, 7_100_000.0, 100_000, 2500))
    }

    @Test fun manualStartWaitsForUsableSamples() {
        val controller = AutomaticDisplayLevels()
        val empty = frame(FloatArray(64) { Float.NaN })
        assertNull(controller.update(empty, 1_000_000.0, 100_000, 0, automatic = false))
        val valid = frame(FloatArray(64) { -115f })
        assertNotNull(controller.update(valid, 1_000_000.0, 100_000, 1, automatic = false))
    }

    @Test fun manualDbScaleFreezesAndRecalibratesOnNewSession() {
        val controller = AutomaticDisplayLevels()
        val weak = frame(FloatArray(1024) { -105f })
        val strong = frame(FloatArray(1024) { -60f })
        val initial = controller.update(weak, 1_000_000.0, 100_000, 0, automatic = false)!!
        assertTrue(initial.waterfall.low < -105f)
        assertSame(initial, controller.update(strong, 1_000_000.0, 100_000, 500, automatic = false))
        val next = controller.update(strong.copy(sessionId = 2), 1_000_000.0, 100_000, 600, automatic = false)!!
        assertEquals(-63f, next.waterfall.low, .001f)
    }

    @Test fun smallChangesAccumulateWithoutPublishingEveryFrame() {
        val controller = AutomaticDisplayLevels()
        val first = controller.update(frame(FloatArray(1024) { -100f }), 1_000_000.0, 100_000, 1000)!!
        val shifted = frame(FloatArray(1024) { -99f })
        assertSame(first, controller.update(shifted, 1_000_000.0, 100_000, 1034))
        repeat(30) { controller.update(shifted, 1_000_000.0, 100_000, 1068L + it * 34) }
        assertTrue(controller.levels!!.spectrum.low > first.spectrum.low + .25f)
    }

    @Test fun weakFloorIsVisibleAndOneStrongPeakDoesNotChangeTheRange() {
        val bins = FloatArray(1024) { -130f }
        val normal = AutomaticDisplayLevels().update(frame(bins), 1_000_000.0, 100_000, 1000)!!
        assertTrue(normal.waterfall.low < -130 && normal.waterfall.high > -130)
        assertTrue(normal.spectrum.low < -130 && normal.spectrum.high > -130)
        bins[512] = 0f
        assertEquals(normal, AutomaticDisplayLevels().update(frame(bins), 1_000_000.0, 100_000, 1000))
        assertEquals(0f, bins[512], 0f)
        assertNotNull(AutomaticDisplayLevels().update(frame(bins), 975_000.0, 100, 1000))
    }

    @Test fun smoothsChangesAndUsesTheVisiblePartOfTheBand() {
        val bins = FloatArray(1024) { if (it < 512) -120f else -70f }
        val controller = AutomaticDisplayLevels()
        val left = controller.update(frame(bins), 975_000.0, 50_000, 1000)!!
        val right = controller.update(frame(bins), 1_025_000.0, 50_000, 1100)!!
        assertTrue(right.waterfall.low > left.waterfall.low)
        assertTrue(right.waterfall.low < -73f)
        val reset = controller.update(frame(bins, 2), 1_025_000.0, 50_000, 1200)!!
        assertEquals(-73f, reset.waterfall.low, .01f)
        assertNull(AutomaticDisplayLevels().update(frame(FloatArray(64) { Float.NaN }), 1_000_000.0, 100_000, 1000))
    }

    @Test fun historyRetainsWeakAndStrongLevelsForAutoWhileDefaultsStayFixed() {
        val bins = FloatArray(16) { -130f }.apply { this[8] = -10f }
        val history = WaterfallHistory(16, 2)
        history.append(frame(bins))
        val row = history.rowAtAge(0)
        assertEquals(-130f, history.dbAt(row, 0), .01f)
        assertEquals(0, history.levelAt(row, 0))
        assertEquals(-10f, history.dbAt(row, 8), .01f)
        assertEquals(255, history.levelAt(row, 8))
        assertEquals(-120f, DisplayLevels.defaults(false).spectrum.low, 0f)
        assertEquals(-94f, DisplayLevels.defaults(true).spectrum.low, 0f)
        assertEquals(-25f, DisplayLevels.defaults(false).waterfall.high, 0f)
    }
}
