package com.example.sdr.ui.receiver

import com.example.sdr.ui.localization.optionLabel
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.ReceiverGain
import com.example.sdr.ui.components.toolbarButtonSurface
import com.example.sdr.ui.theme.RadiolaColors
import kotlin.math.abs
import kotlin.math.roundToInt

private val GainThumbRadius = 6.dp

@Composable
internal fun GainPanel(gain: ReceiverGain, gainSteps: List<Int>, onChange: (ReceiverGain) -> Unit, modifier: Modifier = Modifier) {
    val value = if (gain.rfAgc) stringResource(R.string.ui_auto_short)
        else stringResource(R.string.ui_tcp_gain_value, gain.gainTenthsDb / 10.0)
    val readoutWidth = 46.dp
    val sliderHeight = 20.dp
    // Balance the touch area below the visible thumb without shrinking the slider.
    Column(modifier.padding(top = sliderHeight / 2 - GainThumbRadius), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            GainToggle("RF AGC", gain.rfAgc, Modifier.weight(.8f)) { onChange(gain.copy(rfAgc = !gain.rfAgc)) }
            GainToggle("AUDIO AGC", gain.audioAgc, Modifier.weight(1f)) { onChange(gain.copy(audioAgc = !gain.audioAgc)) }
            GainToggle("BIAS-T", gain.biasT, Modifier.width(readoutWidth)) { onChange(gain.copy(biasT = !gain.biasT)) }
        }
        Row(Modifier.fillMaxWidth().height(sliderHeight), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            GainSlider(gain, gainSteps, onChange, Modifier.weight(1f).fillMaxHeight())
            Box(Modifier.width(readoutWidth), contentAlignment = Alignment.CenterEnd) {
                Text(value, color = if (gain.rfAgc) RadiolaColors.secondaryText else RadiolaColors.primary,
                    fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun GainSlider(
    gain: ReceiverGain, gainSteps: List<Int>, onChange: (ReceiverGain) -> Unit,
    modifier: Modifier,
) {
    val gainDescription = stringResource(R.string.ui_rf_gain)
    val currentGain by rememberUpdatedState(gain)
    val currentChange by rememberUpdatedState(onChange)
    val index = gainSteps.indices.minByOrNull { abs(gainSteps[it] - gain.gainTenthsDb) } ?: 0
    Canvas(
        modifier
            .semantics {
                contentDescription = gainDescription
                progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..gainSteps.lastIndex.toFloat(), maxOf(0, gainSteps.size - 2))
                setProgress { value ->
                    if (!gain.rfAgc && gainSteps.isNotEmpty()) {
                        onChange(gain.copy(gainTenthsDb = gainSteps[value.roundToInt().coerceIn(gainSteps.indices)]))
                        true
                    } else false
                }
            }
            .pointerInput(gain.rfAgc, gainSteps) {
                if (!gain.rfAgc && gainSteps.isNotEmpty()) {
                    val inset = 7.dp.toPx()
                    fun update(x: Float) {
                        val fraction = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                        val selected = (fraction * gainSteps.lastIndex).roundToInt()
                        currentChange(currentGain.copy(gainTenthsDb = gainSteps[selected]))
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        update(down.position.x)
                        do {
                            val event = awaitPointerEvent()
                            val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                            pointer.consume()
                            update(pointer.position.x)
                        } while (pointer.pressed)
                    }
                }
            }
    ) {
        val inset = 7.dp.toPx()
        val y = size.height / 2
        val x = inset + (size.width - 2 * inset) * index / maxOf(1, gainSteps.lastIndex)
        val thumb = Offset(x, y)
        val color = if (gain.rfAgc) RadiolaColors.secondaryText.copy(alpha = .4f) else RadiolaColors.primary
        val thickness = 2.dp.toPx()
        val start = Offset(thickness / 2, y)
        drawLine(RadiolaColors.border, start, Offset(size.width - thickness / 2, y), thickness, StrokeCap.Round)
        drawLine(color, start, thumb, thickness, StrokeCap.Round)
        drawCircle(RadiolaColors.surface, GainThumbRadius.toPx(), thumb)
        drawCircle(color, 5.dp.toPx(), thumb)
        drawCircle(RadiolaColors.surface, 2.dp.toPx(), thumb)
    }
}

@Composable
private fun GainToggle(label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val title = optionLabel(label)
    val description = title + " " + stringResource(if (enabled) R.string.ui_on else R.string.ui_off_access)
    Box(
        modifier.fillMaxHeight().toolbarButtonSurface(active = enabled)
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.width(3.dp).height(3.dp).background(
                if (enabled) RadiolaColors.primary else RadiolaColors.border, RoundedCornerShape(2.dp)))
            Text(title, color = if (enabled) RadiolaColors.primary else RadiolaColors.secondaryText,
                fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}
