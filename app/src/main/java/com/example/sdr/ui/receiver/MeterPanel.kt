package com.example.sdr.ui.receiver

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.audio.ReceiverVolume
import com.example.sdr.ui.theme.RadiolaColors
import kotlin.math.roundToInt

private const val HOLD_MS = 3_000L
private enum class Press { TAP, DRAG, CANCEL }

// Delay taps until release. Crossing touch slop cancels the hold for the whole drag.
@Composable
internal fun Modifier.meterInput(
    action: String,
    onTap: (Float) -> Unit,
    onDrag: ((Float) -> Unit)? = null,
    onFinish: () -> Unit = {},
): Modifier {
    val tap by rememberUpdatedState(onTap)
    val move by rememberUpdatedState(onDrag)
    val finish by rememberUpdatedState(onFinish)
    return semantics {
        onLongClick(action) { ReceiverVolume.togglePanel(); true }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val press = withTimeoutOrNull(HOLD_MS) {
                var result: Press? = null
                while (result == null) {
                    val change = awaitPointerEvent().changes.singleOrNull()
                    result = when {
                        change == null || change.isConsumed || change.id != down.id -> Press.CANCEL
                        change.changedToUp() -> {
                            // Releasing an unfinished hold must not retune SQL or change the volume.
                            if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis)
                                Press.TAP else Press.CANCEL
                        }
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop -> Press.DRAG
                        else -> null
                    }
                }
                result
            }
            when (press) {
                null -> ReceiverVolume.togglePanel()
                Press.CANCEL -> Unit
                Press.TAP -> {
                    val up = currentEvent.changes.first()
                    up.consume()
                    tap(up.position.x)
                    finish()
                }
                Press.DRAG -> {
                    val update = move ?: return@awaitEachGesture
                    val change = currentEvent.changes.first()
                    change.consume()
                    try {
                        update(change.position.x)
                        drag(down.id) {
                            it.consume()
                            update(it.position.x)
                        }
                    } finally {
                        finish()
                    }
                }
            }
        }
    }
}

@Composable
internal fun VolumePanel() {
    val percent = ReceiverVolume.percent
    val muted = percent == 0
    val signal = stringResource(R.string.meter_show_signal)
    val label = stringResource(R.string.meter_volume)
    val muteAction = stringResource(if (muted) R.string.meter_unmute else R.string.meter_mute)
    val accent = RadiolaColors.primary
    val secondary = RadiolaColors.secondaryText
    val inset = with(LocalDensity.current) { 6.dp.toPx() }
    var width by remember { mutableIntStateOf(0) }
    fun adjust(x: Float) {
        if (width > 2 * inset) ReceiverVolume.adjust(((x - inset) * 100 / (width - 2 * inset)).roundToInt())
    }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(28.dp).fillMaxHeight()
            .meterInput(signal, onTap = { ReceiverVolume.toggleMute() })
            .semantics {
                role = Role.Button
                onClick(muteAction) { ReceiverVolume.toggleMute(); true }
                contentDescription = muteAction
            }) {
            val color = if (muted) secondary else accent
            val unit = 1.dp.toPx()
            val x = center.x - 1.dp.toPx()
            val y = center.y
            val speaker = Path().apply {
                moveTo(x - 7 * unit, y - 3 * unit)
                lineTo(x - 4 * unit, y - 3 * unit)
                lineTo(x, y - 6 * unit)
                lineTo(x, y + 6 * unit)
                lineTo(x - 4 * unit, y + 3 * unit)
                lineTo(x - 7 * unit, y + 3 * unit)
                close()
            }
            drawPath(speaker, color)
            if (muted) {
                for (sign in -1..1 step 2) drawLine(color, Offset(x + 3 * unit, y - sign * 2 * unit),
                    Offset(x + 7 * unit, y + sign * 2 * unit), 1.4f * unit, StrokeCap.Round)
            } else {
                val stroke = Stroke(1.4f * unit, cap = StrokeCap.Round)
                for (r in 4..7 step 3) {
                    val radius = r * unit
                    drawArc(color, -42f, 84f, false, Offset(x - radius, y - radius),
                        Size(radius * 2, radius * 2), style = stroke)
                }
            }
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().onSizeChanged { width = it.width }
            .meterInput(signal, ::adjust, ::adjust, ReceiverVolume::save)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(percent.toFloat(), 0f..100f, 99)
                setProgress { ReceiverVolume.adjust(it.roundToInt()); ReceiverVolume.save(); true }
            }) {
            val start = Offset(inset, center.y)
            val end = Offset(size.width - inset, center.y)
            val knob = start + (end - start) * (percent / 100f)
            drawLine(secondary.copy(alpha = .35f), start, end, 3.dp.toPx(), StrokeCap.Round)
            drawLine(accent, start, knob, 3.dp.toPx(), StrokeCap.Round)
            drawCircle(accent, 4.5.dp.toPx(), knob)
        }
        Text("$percent%", Modifier.width(40.dp).fillMaxHeight().meterInput(signal, onTap = {})
            .wrapContentHeight(), color = accent, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}
