package com.example.sdr

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.ui.receiver.DisplayDbRange
import com.example.sdr.ui.receiver.WaterfallView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WaterfallDisplayLevelsTest {
    @Test fun largeRemoteFftSurvivesHistoryWrapAndKeepsPeakAtRightEdge() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val work = java.util.concurrent.FutureTask {
            val count = 65536
            val history = WaterfallHistory(count)
            val view = WaterfallView(instrumentation.targetContext, history, minimumRenderWidth = count)
            view.setPalette(com.example.sdr.platform.WaterfallTheme.MONOCHROME)
            view.layout(0, 0, 8192, 160)
            view.setTuning(7_100_000, 100_000)
            val bins = FloatArray(count) { -94f }.apply { this[lastIndex] = -25f }
            for (i in 1..161) {
                history.append(SpectrumFrame(bins, 7_100_000, i.toLong(), sessionId = 1, spanHz = 100_000))
                view.refresh()
            }
            val image = Bitmap.createBitmap(8192, 160, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            assertEquals(android.graphics.Color.BLACK, image.getPixel(8190, 0))
            assertEquals(android.graphics.Color.WHITE, image.getPixel(8191, 0))
            assertEquals(android.graphics.Color.WHITE, image.getPixel(8191, 159))
        }
        instrumentation.runOnMainSync(work)
        work.get()
    }

    @Test fun highZoomResolvesAdjacentBinsAfterPanningAcrossAWideFft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val work = java.util.concurrent.FutureTask {
            val count = 131072
            val history = WaterfallHistory(count, 1)
            val bins = FloatArray(count) { -94f }
            bins[1024] = -25f
            bins[count - 1024] = -25f
            history.append(SpectrumFrame(bins, 1_000_000, 1, sessionId = 1, spanHz = count))
            val view = WaterfallView(instrumentation.targetContext, history, minimumRenderWidth = count)
            view.setPalette(com.example.sdr.platform.WaterfallTheme.MONOCHROME)
            view.layout(0, 0, 512, 1)
            val image = Bitmap.createBitmap(512, 1, Bitmap.Config.ARGB_8888)
            for (bin in listOf(1024, count - 1024, 1024)) {
                view.setTuning(1_000_000L + bin - count / 2, 512)
                view.draw(Canvas(image))
                assertEquals(android.graphics.Color.BLACK, image.getPixel(255, 0))
                assertEquals(android.graphics.Color.WHITE, image.getPixel(256, 0))
                assertEquals(android.graphics.Color.BLACK, image.getPixel(257, 0))
            }
        }
        instrumentation.runOnMainSync(work)
        work.get()
    }

    @Test fun clearingHistoryPaintsTheWholeWaterfallWithoutReplacingTheView() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val history = WaterfallHistory(16, 4)
            history.append(SpectrumFrame(FloatArray(16) { -25f }, 1_000_000, 10,
                sessionId = 10, spanHz = 100_000))
            val view = WaterfallView(instrumentation.targetContext, history, minimumRenderWidth = 16)
            view.layout(0, 0, 64, 32)
            view.setTuning(1_000_000, 100_000)
            fun pixels(): IntArray {
                view.refresh()
                val bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                return IntArray(64 * 32).also { bitmap.getPixels(it, 0, 64, 0, 0, 64, 32) }
            }
            val live = pixels()
            history.clear()
            val stopped = pixels()
            assertFalse(live.contentEquals(stopped))
            assertTrue(stopped.all { it == android.graphics.Color.rgb(1, 10, 54) })
            repeat(3) { history.clear(); assertArrayEquals(stopped, pixels()) }
            view.setPalette(com.example.sdr.platform.WaterfallTheme.AMBER)
            assertTrue(pixels().all { it == android.graphics.Color.rgb(17, 20, 22) })
            view.setPalette(com.example.sdr.platform.WaterfallTheme.MONOCHROME)
            assertTrue(pixels().all { it == android.graphics.Color.BLACK })
            view.setPalette(com.example.sdr.platform.WaterfallTheme.CLASSIC)
            assertArrayEquals(stopped, pixels())
            history.append(SpectrumFrame(FloatArray(16) { -25f }, 1_000_000, 1,
                sessionId = 1, spanHz = 100_000))
            assertArrayEquals(live, pixels())
        }
    }

    @Test fun disablingAutoRestoresTheEntireHistoryWithoutWaitingForNewRows() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val history = WaterfallHistory(16, 4)
            repeat(4) { row -> history.append(SpectrumFrame(FloatArray(16) { -135f + it * 6 + row },
                1_000_000, row + 1L, sessionId = 1, spanHz = 100_000)) }
            val view = WaterfallView(instrumentation.targetContext, history, minimumRenderWidth = 16)
            view.layout(0, 0, 64, 32)
            view.setTuning(1_000_000, 100_000)
            fun pixels(): IntArray {
                view.refresh()
                val bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                return IntArray(64 * 32).also { bitmap.getPixels(it, 0, 64, 0, 0, 64, 32) }
            }
            val defaults = pixels()
            view.setDisplayRange(DisplayDbRange(-138f, -78f))
            assertFalse(defaults.contentEquals(pixels()))
            view.setDisplayRange(null)
            assertArrayEquals(defaults, pixels())
        }
    }
}
