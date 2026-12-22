package com.example.sdr.ui

import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlin.math.pow

/** Compose normalizes upward wheel motion to negative Y. Keep fractional scroll deltas. */
@Composable
private fun Modifier.mouseWheel(onWheel: (Offset, Float, IntSize) -> Unit): Modifier {
    val wheel by rememberUpdatedState(onWheel)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull() ?: continue
                val ticks = -change.scrollDelta.y
                val position = change.position
                if (position.x < 0f || position.y < 0f || position.x >= size.width || position.y >= size.height) continue
                if (change.isConsumed || !ticks.isFinite() || ticks == 0f) continue
                wheel(position, ticks, size)
                change.consume()
            }
        }
    }
}

@Composable
internal fun Modifier.wheelZoom(factorPerTick: Float = 1.2f, onZoom: (Offset, Float, IntSize) -> Unit) =
    mouseWheel { position, ticks, size -> onZoom(position, factorPerTick.pow(ticks.coerceIn(-32f, 32f)), size) }

@Composable
internal fun Modifier.panAndZoom(onTransform: (IntSize, Offset, Offset, Float) -> Unit): Modifier {
    val transform by rememberUpdatedState(onTransform)
    return wheelZoom { anchor, scale, size -> transform(size, anchor, Offset.Zero, scale) }
        .pointerInput(Unit) {
            detectTransformGestures { anchor, pan, scale, _ -> transform(size, anchor, pan, scale) }
        }
}

internal class WheelSteps {
    private var unit = 0L
    private var remainder = 0f

    fun delta(ticks: Float, stepHz: Long?): Long {
        if (unit != stepHz || ticks * remainder < 0f) remainder = 0f
        unit = stepHz ?: return 0L
        // Mouse bridges can amplify a single detent. Limit tuning to one step
        // per event while accumulating fractional input from precision wheels.
        val total = remainder + ticks.coerceIn(-1f, 1f)
        val steps = total.toInt()
        remainder = total - steps
        return steps * unit
    }
}

@Composable
internal fun Modifier.tuningWheel(stepAt: (Offset) -> Long?, onStep: (Long) -> Unit): Modifier {
    val steps = remember { WheelSteps() }
    return mouseWheel { position, ticks, _ ->
        val delta = steps.delta(ticks, stepAt(position))
        if (delta != 0L) onStep(delta)
    }
}
