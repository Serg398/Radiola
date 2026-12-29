package com.example.sdr

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.core.view.allViews
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.platform.SpectrumSmoothing
import com.example.sdr.ui.receiver.ReceiverPlots
import com.example.sdr.ui.receiver.ReceiverPlotState
import com.example.sdr.ui.receiver.ReceiverPlotNavigation
import com.example.sdr.ui.receiver.DisplayDbRange
import com.example.sdr.ui.receiver.WaterfallView
import com.example.sdr.ui.receiver.WaterfallDrawCounter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WaterfallDisplayLevelsTest {
    @Test fun localAndRemotePlotsDrawEveryRowAcrossSourceSwitches() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val local = WaterfallHistory(8192)
            val remote = WaterfallHistory(1024)
            val histories = listOf(local, remote, local)
            val pass = mutableStateOf(0)
            val spectrum = mutableStateOf<SpectrumFrame?>(null)
            val finished = histories.map { CountDownLatch(1) }
            val counts = IntArray(histories.size)
            scenario.onActivity { activity ->
                activity.setContent {
                    val index = pass.value
                    val history = histories[index]
                    ReceiverPlots(
                        state = ReceiverPlotState(7_100_000.0, 100_000, 3000, 0, 0,
                            remote = history === remote, showSpectrum = true, showWaterfall = true,
                            receiving = true, spectrumSmoothing = SpectrumSmoothing.MEDIUM, automatic = false),
                        spectrum = spectrum, history = history, automaticLevels = null,
                        favorites = emptyList(), onAutomatic = {}, onFavorite = {}, rds = null,
                        navigation = ReceiverPlotNavigation({}, {}, {})
                    )
                    LaunchedEffect(index) {
                        // Wait for the new AndroidView to attach and draw any retained history.
                        repeat(2) { withFrameNanos { } }
                        val view = activity.window.decorView.allViews.filterIsInstance<WaterfallView>().single()
                        val bins = FloatArray(history.binCount) { -65f }
                        view.draws.reset(0)
                        repeat(12) { row ->
                            val frame = SpectrumFrame(bins, 7_100_000, row + 1L,
                                sessionId = index + 1L, spanHz = 100_000)
                            spectrum.value = frame
                            history.append(frame)
                            withFrameNanos { }
                        }
                        counts[index] = view.draws.sample(1000)
                        finished[index].countDown()
                    }
                }
            }
            histories.indices.forEach { index ->
                scenario.onActivity { pass.value = index }
                assertTrue("Source pass $index stalled", finished[index].await(5, TimeUnit.SECONDS))
                assertEquals("Source pass $index", 12, counts[index])
            }
        }
    }

    @Test fun fpsCountsDrawnUpdatesNotRowsOrRedraws() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val work = java.util.concurrent.FutureTask {
            val history = WaterfallHistory(1024)
            val draws = WaterfallDrawCounter()
            val view = WaterfallView(instrumentation.targetContext, history, draws = draws)
            view.layout(0, 0, 512, 160)
            view.setTuning(7_100_000, 100_000)
            val canvas = Canvas(Bitmap.createBitmap(512, 160, Bitmap.Config.ARGB_8888))
            val bins = FloatArray(1024) { -65f }
            draws.reset(1000)
            repeat(30) { index ->
                history.append(SpectrumFrame(bins, 7_100_000, index + 1L, sessionId = 1, spanHz = 100_000))
                if (index % 2 == 1) {
                    view.draw(canvas)
                    view.draw(canvas)
                }
            }
            assertEquals(15, draws.sample(2000))
            view.draw(canvas)
            history.clear()
            view.draw(canvas)
            assertEquals(0, draws.sample(3000))
        }
        instrumentation.runOnMainSync(work)
        work.get()
    }

    @Test fun waterfallPreservesRowOrderAcrossStripEdgesAndHistoryWrap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val work = java.util.concurrent.FutureTask {
            val history = WaterfallHistory(64, 35)
            val view = WaterfallView(instrumentation.targetContext, history)
            view.setPalette(com.example.sdr.platform.WaterfallTheme.MONOCHROME)
            view.layout(0, 0, 64, 70)
            view.setTuning(7_100_000, 100_000)
            val image = Bitmap.createBitmap(64, 70, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            for (i in 1..73) {
                val bins = FloatArray(64) { -94f }.apply { this[i % size] = -25f }
                history.append(SpectrumFrame(bins, 7_100_000, i.toLong(), sessionId = 1, spanHz = 100_000))
                view.draw(canvas)
                for (age in 0 until history.size) {
                    val x = (i - age) % bins.size
                    assertEquals(android.graphics.Color.WHITE, image.getPixel(x, age * 2))
                    assertEquals(android.graphics.Color.WHITE, image.getPixel(x, age * 2 + 1))
                    assertEquals(android.graphics.Color.BLACK, image.getPixel((x + 1) % bins.size, age * 2))
                }
            }
        }
        instrumentation.runOnMainSync(work)
        work.get()
    }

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
            view.setDisplayRange(DisplayDbRange(-138f, -78f), automatic = true)
            assertFalse(defaults.contentEquals(pixels()))
            view.setDisplayRange(null, automatic = false)
            assertArrayEquals(defaults, pixels())
        }
    }
}
