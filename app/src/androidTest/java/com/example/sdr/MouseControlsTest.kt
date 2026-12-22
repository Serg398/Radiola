package com.example.sdr

import android.os.SystemClock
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
                val down = SystemClock.uptimeMillis()
                fun send(action: Int, x: Float, button: Int = 0, wheel: Float = 0f) {
                    val pointer = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
                    val coordinates = MotionEvent.PointerCoords().apply {
                        this.x = x * view.width
                        y = view.height / 2f
                        setAxisValue(MotionEvent.AXIS_VSCROLL, wheel)
                    }
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
                        arrayOf(pointer), arrayOf(coordinates), 0, button, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
                    try {
                        if (action == MotionEvent.ACTION_SCROLL) view.dispatchGenericMotionEvent(event)
                        else view.dispatchTouchEvent(event)
                    } finally { event.recycle() }
                }
                fun drag(button: Int, end: Float) {
                    send(MotionEvent.ACTION_DOWN, .7f, button)
                    send(MotionEvent.ACTION_MOVE, end, button)
                    send(MotionEvent.ACTION_UP, end)
                }
                drag(MotionEvent.BUTTON_PRIMARY, .7f)
                drag(MotionEvent.BUTTON_SECONDARY, .4f)
                assertEquals(0L, delta)
                assertEquals(0, contacts)
                drag(MotionEvent.BUTTON_PRIMARY, .4f)
                assertTrue("Left drag must tune upwards", delta > 0)
                val tuned = delta
                send(MotionEvent.ACTION_SCROLL, .8f, wheel = 1f)
                assertEquals(1.06f, zoom, .001f)
                send(MotionEvent.ACTION_SCROLL, .2f, wheel = -1f)
                assertEquals(1f, zoom, .001f)
                assertEquals(tuned, delta)
            }
        }
    }
}
