package com.example.sdr.ui.receiver

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.example.sdr.SpectrumFrame
import com.example.sdr.platform.SpectrumSmoothing
import com.example.sdr.telemetry.RenderTimings
import com.example.sdr.ui.theme.RadiolaColors
import kotlin.math.roundToInt

@Composable
internal fun AmberSpectrum(
    valuesState: State<SpectrumFrame?>,
    spectrumSpanHz: Int,
    receiveBandwidthHz: Int,
    channelOffsetHz: Long,
    passbandOffsetHz: Int,
    visibleCenterHz: Double,
    smoothing: SpectrumSmoothing,
    modifier: Modifier = Modifier,
    relative: Boolean = false,
    levels: State<DisplayLevels?>,
) {
    val trace = remember { Path() }
    val fill = remember { Path() }
    val traceSmoother = remember(smoothing) { SpectrumTraceSmoother(smoothing) }
    val axisPaint = remember {
        android.graphics.Paint().apply {
            color = RadiolaColors.secondaryText.toArgb()
            textAlign = android.graphics.Paint.Align.RIGHT
            isAntiAlias = true
        }
    }
    Spacer(modifier.drawWithCache {
        axisPaint.color = RadiolaColors.secondaryText.toArgb()
        val left = ReceiverPlotGeometry.frequencyInset.roundToPx().toFloat()
        val top = 8.dp.toPx()
        val bottom = size.height
        val width = size.width - left
        val height = bottom - top
        val center = left + width * (0.5f + channelOffsetHz.toFloat() / spectrumSpanHz)
        val channelWidth = width * (receiveBandwidthHz.toFloat() / spectrumSpanHz)
        val passbandCenter = center + width * passbandOffsetHz / spectrumSpanHz
        val channelLeft = passbandCenter - channelWidth / 2f
        val channelRight = passbandCenter + channelWidth / 2f
        val fillBrush = Brush.verticalGradient(
            listOf(
                RadiolaColors.adaptive(Color(0xB3205BCB), Color(0xD9EDA345)),
                RadiolaColors.adaptive(Color(0x66205BCB), Color(0x804F351B)),
                RadiolaColors.adaptive(Color(0x26205BCB), Color(0x332E2115))
            ),
            startY = top, endY = bottom
        )
        val traceStroke = Stroke(1.dp.toPx())
        val edge = RadiolaColors.receiveChannel.copy(alpha = 25f / 255f)
        val middleAlpha = if (RadiolaColors.selected == RadiolaColors.Theme.LIGHT) .14f else 56f / 255f
        val channelBrush = Brush.horizontalGradient(
            listOf(edge, RadiolaColors.receiveChannel.copy(alpha = middleAlpha), edge),
            startX = channelLeft, endX = channelRight
        )
        onDrawBehind {
            val started = System.nanoTime()
            val displayRange = levels.value?.spectrum
            val range = displayRange ?: DisplayLevels.defaults(relative).spectrum
            val low = range.low
            val high = range.high
            clipRect(left = left) {
                for (step in 0..3) {
                    val y = top + height * step / 3f
                    drawLine(RadiolaColors.plotGrid, Offset(left, y), Offset(size.width, y), 1f)
                }
                for (step in 0..8) {
                    val x = left + width * step / 8f
                    drawLine(RadiolaColors.plotGrid, Offset(x, top), Offset(x, bottom), 1f)
                }
            }
            axisPaint.textSize = ReceiverPlotGeometry.axisTextSize.toPx()
            val labelRight = left - 2.dp.toPx()
            for (step in 0..3) {
                drawContext.canvas.nativeCanvas.drawText(
                    if (relative && displayRange == null) "${100 - (100f * step / 3).roundToInt()}"
                    else "${(high - (high - low) * step / 3).roundToInt()}", labelRight, top + height * step / 3f + 3.dp.toPx(),
                    axisPaint
                )
            }
            val frame = valuesState.value
            val captureSpan = frame?.spanHz ?: spectrumSpanHz
            val captureCenter = frame?.centerFrequencyHz?.toDouble() ?: visibleCenterHz
            val viewportStart = (0.5 + (visibleCenterHz - captureCenter - spectrumSpanHz * .5) / captureSpan).toFloat()
            val viewportEnd = viewportStart + spectrumSpanHz.toFloat() / captureSpan
            if (frame != null && frame.bins.isNotEmpty()) {
                trace.reset()
                fill.reset()
                val startBin = (viewportStart * frame.bins.size).toInt().coerceIn(0, frame.bins.size)
                val endBin = (viewportEnd * frame.bins.size).toInt().coerceIn(startBin, frame.bins.size)
                val values = traceSmoother.update(frame, startBin, endBin)
                val binCount = endBin - startBin
                val columns = minOf(512, binCount)
                for (index in 0 until columns) {
                    val first = startBin + index * binCount / columns
                    val last = startBin + (index + 1) * binCount / columns
                    var db = values[first]
                    for (bin in first + 1 until last) db = maxOf(db, values[bin])
                    val fraction = (first.toFloat() / frame.bins.size - viewportStart) / (viewportEnd - viewportStart)
                    val x = left + width * fraction
                    val y = bottom - ((db - low) / (high - low)).coerceIn(0f, 1f) * height
                    if (index == 0) {
                        trace.moveTo(x, y)
                        fill.moveTo(x, bottom)
                        fill.lineTo(x, y)
                    } else {
                        trace.lineTo(x, y)
                        fill.lineTo(x, y)
                    }
                }
                if (columns > 0) {
                    val endX = left + width * (endBin.toFloat() / frame.bins.size - viewportStart) / (viewportEnd - viewportStart)
                    fill.lineTo(endX, bottom)
                }
                fill.close()
                clipRect(left = left) {
                    drawPath(fill, fillBrush)
                    drawPath(trace, RadiolaColors.primary, style = traceStroke)
                }
            }
            clipRect(left = left, top = top, right = size.width, bottom = bottom) {
                drawRect(channelBrush, Offset(channelLeft, top), Size(channelWidth, height))
                drawLine(RadiolaColors.receiveChannel.copy(alpha = if (passbandOffsetHz > 0) .08f else .22f), Offset(channelLeft, top), Offset(channelLeft, bottom), .65.dp.toPx())
                drawLine(RadiolaColors.receiveChannel.copy(alpha = if (passbandOffsetHz < 0) .08f else .22f), Offset(channelRight, top), Offset(channelRight, bottom), .65.dp.toPx())
                drawLine(RadiolaColors.receiveChannel.copy(alpha = 201f / 255f), Offset(center, top), Offset(center, bottom), 1.dp.toPx())
            }
            RenderTimings.spectrum.record(System.nanoTime() - started)
        }
    })
}
