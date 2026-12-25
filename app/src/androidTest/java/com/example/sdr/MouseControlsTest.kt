package com.example.sdr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.example.sdr.receiver.TuningStep
import com.example.sdr.ui.receiver.VerticalEncoder
import com.example.sdr.ui.receiver.plotNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MouseControlsTest {
    @Test fun wheelZoomsAndOnlyPrimaryDragTunes() {
        val ready = CountDownLatch(1)
        var zoom = 1f
        var delta = 0L
        var contacts = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { ready.countDown() }.plotNavigation(1_000_000,
                        onStep = { delta += it }, onZoomBy = { zoom *= it }, onContact = { contacts++ }))
                }
            }
            assertTrue("Plot was not laid out", ready.await(5, TimeUnit.SECONDS))
            scenario.onActivity { activity ->
                val view = activity.window.decorView
                fun drag(button: Int, end: Float) {
                    val down = SystemClock.uptimeMillis()
                    view.send(MotionEvent.ACTION_DOWN, .7f, button, down = down)
                    view.send(MotionEvent.ACTION_MOVE, end, button, down = down)
                    view.send(MotionEvent.ACTION_UP, end, down = down)
                }
                drag(MotionEvent.BUTTON_PRIMARY, .7f)
                drag(MotionEvent.BUTTON_SECONDARY, .4f)
                assertEquals(0L, delta)
                assertEquals(0, contacts)
                drag(MotionEvent.BUTTON_PRIMARY, .4f)
                assertTrue("Left drag must tune upwards", delta > 0)
                val tuned = delta
                view.send(MotionEvent.ACTION_SCROLL, .8f, wheel = 1f)
                assertEquals(1.06f, zoom, .001f)
                view.send(MotionEvent.ACTION_SCROLL, .2f, wheel = -1f)
                assertEquals(1f, zoom, .001f)
                assertEquals(tuned, delta)
            }
        }
    }

    @Test fun encoderWheelMovesRibsAndTunesOncePerNotch() {
        val ready = CountDownLatch(1)
        val steps = mutableListOf<Long>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VerticalEncoder({ steps.add(it) }, TuningStep.KHZ_0_1, {},
                        Modifier.fillMaxSize().onGloballyPositioned { ready.countDown() })
                }
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            val moved = CountDownLatch(1)
            scenario.onActivity { activity ->
                val view = activity.window.decorView
                // Sample a strip of ribs away from the step label and fixed centre line.
                fun ribs(): Bitmap {
                    val strip = Bitmap.createBitmap(2, view.height / 6, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(strip)
                    canvas.translate(-view.width / 2f, -view.height / 3f)
                    view.draw(canvas)
                    return strip
                }
                val before = ribs()
                view.send(MotionEvent.ACTION_SCROLL, .5f, wheel = 8f)
                assertEquals(listOf(100L), steps)
                val deadline = SystemClock.uptimeMillis() + 300
                fun checkFrame() {
                    if (!before.sameAs(ribs())) moved.countDown()
                    else if (SystemClock.uptimeMillis() < deadline) view.postOnAnimation { checkFrame() }
                }
                view.postOnAnimation { checkFrame() }
            }
            assertTrue("Encoder ribs stayed still", moved.await(1, TimeUnit.SECONDS))
            scenario.onActivity { activity ->
                activity.window.decorView.send(MotionEvent.ACTION_SCROLL, .5f, wheel = -1f)
                assertEquals(listOf(100L, -100L), steps)
            }
        }
    }

    private fun View.send(action: Int, x: Float, button: Int = 0, wheel: Float = 0f, down: Long = SystemClock.uptimeMillis()) {
        val pointer = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coordinates = MotionEvent.PointerCoords().apply {
            this.x = x * width
            y = height / 2f
            setAxisValue(MotionEvent.AXIS_VSCROLL, wheel)
        }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
            arrayOf(pointer), arrayOf(coordinates), 0, button, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        try {
            if (action == MotionEvent.ACTION_SCROLL) dispatchGenericMotionEvent(event)
            else dispatchTouchEvent(event)
        } finally { event.recycle() }
    }
}
