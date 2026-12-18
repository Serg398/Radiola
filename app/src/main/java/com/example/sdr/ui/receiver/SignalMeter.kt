package com.example.sdr.ui.receiver

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.platform.SignalMeterInertia
import com.example.sdr.receiver.OnlineReceiverSession
import com.example.sdr.receiver.ReceiverSquelch
import com.example.sdr.ui.components.ToolbarCaptionStyle
import com.example.sdr.ui.components.ToolbarValueStyle
import com.example.sdr.ui.components.toolbarButtonSurface
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

private const val SIGNAL_METER_MAXIMUM = 124f // S9 (54 dB above S0) + 70 dB.

private val ticks = listOf(0f to "0", 6f to "1", 18f to "3", 30f to "5", 42f to "7",
    54f to "9", 64f to "+10", 84f to "+30", 104f to "+50", 124f to "+70")

// The scale and reflections change only with theme, density or size.
private fun Modifier.analogDial() = drawWithCache {
    val left = 10.dp.toPx()
    val right = maxOf(left + 1f, size.width - 66.dp.toPx())
    val width = right - left
    fun position(db: Float) = db / SIGNAL_METER_MAXIMUM
    val scaleY = size.height - 10.dp.toPx()
    val glassLeft = left - 8.dp.toPx()
    val glassRight = right + 12.dp.toPx()
    val glassTop = 1.dp.toPx()
    val glassBottom = size.height - 1.dp.toPx()
    val glassSize = Size(glassRight - glassLeft, glassBottom - glassTop)
    val glassCorner = CornerRadius(3.dp.toPx())
    val dial = obtainGraphicsLayer()
    val cover = obtainGraphicsLayer()
    dial.record {
        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        drawRoundRect(Brush.verticalGradient(listOf(
            RadiolaColors.border.copy(alpha = .22f),
            RadiolaColors.plot,
            RadiolaColors.sidebar.copy(alpha = .6f)
        )), Offset(glassLeft, glassTop), glassSize, glassCorner)
        drawLine(RadiolaColors.secondaryText.copy(alpha = .65f), Offset(left, scaleY),
            Offset(right, scaleY), .65.dp.toPx())
        labelPaint.textAlign = android.graphics.Paint.Align.CENTER
        labelPaint.textSize = 9.sp.toPx()
        for (value in 0..124 step 2) {
            val fraction = position(value.toFloat())
            val x = left + width * fraction
            val y = scaleY
            val major = ticks.any { it.first == value.toFloat() }
            drawLine(if (value > 54) RadiolaColors.warning.copy(alpha = .8f) else RadiolaColors.secondaryText.copy(alpha = .7f),
                Offset(x, y), Offset(x, y - (if (major) 3f else 1.5f).dp.toPx()), .65.dp.toPx())
        }
        for ((value, label) in ticks) {
            val fraction = position(value)
            labelPaint.color = if (value > 54f) RadiolaColors.warning.toArgb()
                else RadiolaColors.secondaryText.toArgb()
            drawContext.canvas.nativeCanvas.drawText(label, left + width * fraction,
                scaleY - 5.dp.toPx(), labelPaint)
        }
    }
    cover.record {
        // Curved reflections and edge shading give the cover a convex lens profile.
        val glassOutline = Path().apply {
            addRoundRect(RoundRect(Rect(Offset(glassLeft, glassTop), glassSize), glassCorner))
        }
        clipPath(glassOutline) {
            drawRect(Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (RadiolaColors.dark) .12f else .30f),
                .16f to Color.White.copy(alpha = .04f),
                .5f to Color.Transparent,
                .83f to Color.Black.copy(alpha = .04f),
                1f to Color.Black.copy(alpha = if (RadiolaColors.dark) .25f else .12f),
                startY = glassTop, endY = glassBottom),
                Offset(glassLeft, glassTop), glassSize)
            val reflection = Path().apply {
                moveTo(glassLeft, glassTop)
                lineTo(glassRight, glassTop)
                lineTo(glassRight, glassTop + glassSize.height * .22f)
                quadraticTo(glassLeft + glassSize.width * .5f, glassTop + glassSize.height * .68f,
                    glassLeft, glassTop + glassSize.height * .28f)
                close()
            }
            drawPath(reflection, Brush.verticalGradient(listOf(
                Color.White.copy(alpha = if (RadiolaColors.dark) .09f else .18f),
                Color.White.copy(alpha = .02f)), startY = glassTop, endY = glassTop + glassSize.height * .55f))
            drawRect(Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = .10f),
                .025f to Color.Transparent,
                .975f to Color.Transparent,
                1f to Color.Black.copy(alpha = .10f),
                startX = glassLeft, endX = glassRight), Offset(glassLeft, glassTop), glassSize)
            drawLine(Color.White.copy(alpha = if (RadiolaColors.dark) .2f else .65f),
                Offset(glassLeft + 4.dp.toPx(), glassTop + 1.dp.toPx()),
                Offset(glassRight - 4.dp.toPx(), glassTop + 1.dp.toPx()), .7.dp.toPx())
            drawLine(Color.White.copy(alpha = if (RadiolaColors.dark) .1f else .35f),
                Offset(glassLeft + 6.dp.toPx(), glassBottom - 1.dp.toPx()),
                Offset(glassRight - 6.dp.toPx(), glassBottom - 1.dp.toPx()), .6.dp.toPx())
        }
        drawRoundRect(RadiolaColors.border.copy(alpha = .9f), Offset(glassLeft, glassTop),
            glassSize, glassCorner, style = Stroke(.75.dp.toPx()))
    }
    onDrawWithContent {
        drawLayer(dial)
        drawContent()
        drawLayer(cover)
    }
}

@Composable
internal fun WebSdrSignalMeter(session: OnlineReceiverSession, squelch: ReceiverSquelch, open: Boolean,
    onSquelchChange: (ReceiverSquelch) -> Unit, modifier: Modifier, analog: Boolean = true,
    inertia: SignalMeterInertia = SignalMeterInertia.MEDIUM) {
    val signal = session.signalDbm
    SignalMeter({ (signal ?: -127f) + 37f }, squelch, session.squelchOpen, onSquelchChange, modifier,
        remote = true, signalAvailable = signal != null, analog = analog, inertia = inertia)
}

@Composable
internal fun SignalMeter(
    dbfs: () -> Float, squelch: ReceiverSquelch, open: Boolean,
    onSquelchChange: (ReceiverSquelch) -> Unit, modifier: Modifier = Modifier,
    remote: Boolean = false, signalAvailable: Boolean = true, analog: Boolean = true,
    inertia: SignalMeterInertia = SignalMeterInertia.MEDIUM,
) {
    val currentSquelch by rememberUpdatedState(squelch)
    val currentSignal by rememberUpdatedState(dbfs)
    val currentInertia by rememberUpdatedState(inertia)
    val currentSignalAvailable by rememberUpdatedState(signalAvailable)
    var displayedSignal by remember { mutableFloatStateOf(dbfs().coerceIn(-90f, 34f)) }
    val inertiaEnabled = inertia != SignalMeterInertia.DISABLED
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Critically damped movement retains velocity when readings change, like a moving-coil meter.
    // A quicker attack and slower release follow speech without snapping between samples.
    LaunchedEffect(inertiaEnabled, analog, lifecycle) {
        if (!inertiaEnabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val motion = SignalMeterMotion(displayedSignal)
            var previousTime = System.nanoTime()
            fun target() = if (currentSignalAvailable) currentSignal() else -90f
            snapshotFlow { target() }.collect {
                val now = System.nanoTime()
                if (now - previousTime > 100_000_000L) previousTime = now
                var moving = true
                while (moving) {
                    val time = withFrameNanos { it }
                    if (time - previousTime < 33_000_000L) continue
                    moving = motion.advance(target(), (time - previousTime) / 1_000_000_000f, currentInertia)
                    previousTime = time
                    displayedSignal = motion.readout(analog)
                }
            }
        }
    }
    val changeSquelch by rememberUpdatedState(onSquelchChange)
    var meterWidth by remember { mutableIntStateOf(1) }
    val density = LocalDensity.current
    fun setThreshold(x: Float) {
        val left = with(density) { 10.dp.toPx() }
        val right = maxOf(left + 1f, meterWidth - with(density) { 66.dp.toPx() })
        val db = (-90f + SIGNAL_METER_MAXIMUM * ((x - left) / (right - left)).coerceIn(0f, 1f))
            .coerceIn(ReceiverSquelch.MIN_THRESHOLD, ReceiverSquelch.MAX_THRESHOLD).roundToInt().toFloat()
        changeSquelch(currentSquelch.copy(thresholdDbfs = db))
    }
    // Relative display only: raw dBFS is not calibrated antenna power.
    fun position(value: Float) = value / SIGNAL_METER_MAXIMUM
    fun level() = ((if (inertiaEnabled) displayedSignal else dbfs()) + 90f).coerceIn(0f, SIGNAL_METER_MAXIMUM)
    fun reading(level: Float): String {
        if (!signalAvailable) return "S0"
        if (level <= 54f) return "S${(level / 6f).roundToInt()}"
        val over = (level - 54f).roundToInt()
        return if (over == 0) "S9" else "S9 +$over"
    }
    val squelchDescription = stringResource(R.string.ui_squelch_access,
        stringResource(if (squelch.enabled) R.string.ui_on else R.string.ui_off_access))
    val resources = androidx.compose.ui.platform.LocalResources.current
    val labelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    Row(modifier.background(RadiolaColors.surface, RoundedCornerShape(5.dp)), verticalAlignment = Alignment.CenterVertically) {

        Column(
            Modifier.width(38.dp).height(28.dp)
                .toolbarButtonSurface(squelch.enabled)
                .clickable { onSquelchChange(squelch.copy(enabled = !squelch.enabled)) }
                .semantics { contentDescription = squelchDescription },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            Text("SQL", Modifier.height(10.dp), color = if (squelch.enabled) RadiolaColors.primary else RadiolaColors.secondaryText, fontSize = 8.sp, fontWeight = FontWeight.Normal,
                style = ToolbarCaptionStyle)
            Text(if (!squelch.enabled) stringResource(R.string.ui_off) else if (open) stringResource(R.string.ui_open) else stringResource(R.string.ui_mute), Modifier.height(13.dp),
                color = if (squelch.enabled) RadiolaColors.primary else RadiolaColors.secondaryText, fontSize = 11.sp,
                style = ToolbarValueStyle)
        }
        Spacer(Modifier.width(if (analog) 4.dp else 6.dp))
        Canvas(
            Modifier.weight(1f).fillMaxHeight().onSizeChanged { meterWidth = it.width }
                .pointerInput(remote) { detectTapGestures(onTap = { setThreshold(it.x) }) }
                .pointerInput(remote) {
                    detectDragGestures(
                        onDragStart = { setThreshold(it.x) },
                        onDrag = { change, _ -> change.consume(); setThreshold(change.position.x) }
                    )
                }
                .semantics {
                    run {
                    progressBarRangeInfo = ProgressBarRangeInfo(squelch.thresholdDbfs,
                        ReceiverSquelch.MIN_THRESHOLD..ReceiverSquelch.MAX_THRESHOLD, 123)
                    setProgress { changeSquelch(currentSquelch.copy(thresholdDbfs =
                        it.coerceIn(ReceiverSquelch.MIN_THRESHOLD, ReceiverSquelch.MAX_THRESHOLD))); true }
                    }
                }
                .background(RadiolaColors.surface, RoundedCornerShape(5.dp))
                .then(if (analog) remember(RadiolaColors.selected) { Modifier.analogDial() } else Modifier)
                .semantics {
                    contentDescription = when {
                        !signalAvailable -> resources.getString(R.string.ui_signal_unavailable)
                        remote -> resources.getString(R.string.ui_signal_remote, reading(level()), (dbfs() - 37f).roundToInt())
                        else -> resources.getString(R.string.ui_signal_relative, reading(level()), dbfs().roundToInt())
                    }
                }
        ) {
            // Observe the needle in the draw phase without recomposing the toolbar.
            val level = level()
            val reading = reading(level)
            val left = 10.dp.toPx()
            val right = maxOf(left + 1f, size.width - 66.dp.toPx())
            val width = right - left
            if (analog) {
            val glassTop = 1.dp.toPx()
            val glassBottom = size.height - 1.dp.toPx()
            val fraction = position(if (signalAvailable) level else 0f)
            val needleX = left + width * fraction
            val needleTop = glassTop
            val needleBottom = glassBottom - 3.dp.toPx()
            drawLine(Color.Black.copy(alpha = .15f),
                Offset(needleX + 1.dp.toPx(), needleTop + 1.dp.toPx()),
                Offset(needleX + 1.dp.toPx(), needleBottom + 1.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            val needleColor = RadiolaColors.adaptive(Color(0xFFC62828), Color(0xFFFF5950))
            val needle = Path().apply {
                moveTo(needleX - 1.dp.toPx(), needleTop)
                lineTo(needleX + 1.dp.toPx(), needleTop)
                lineTo(needleX + .65.dp.toPx(), needleBottom - 2.dp.toPx())
                lineTo(needleX, needleBottom)
                lineTo(needleX - .65.dp.toPx(), needleBottom - 2.dp.toPx())
                close()
            }
            drawPath(needle, needleColor)
            val sqlX = left + width * position(squelch.thresholdDbfs + 90f)
            val sqlColor = if (!squelch.enabled) RadiolaColors.secondaryText.copy(alpha = 0.6f) else if (open) RadiolaColors.primary else RadiolaColors.text
            val triangle = Path().apply {
                moveTo(sqlX, size.height - 7.5.dp.toPx())
                lineTo(sqlX - 4.5.dp.toPx(), size.height - .5.dp.toPx())
                lineTo(sqlX + 4.5.dp.toPx(), size.height - .5.dp.toPx())
                close()
            }
            drawPath(triangle, sqlColor)
            } else {
            val barHeight = 5.dp.toPx()
            val barTop = (size.height - barHeight) / 2f + 2.dp.toPx()
            val labelY = barTop - 4.dp.toPx()
            val markerBottom = barTop + barHeight + 8.dp.toPx()
            labelPaint.textAlign = android.graphics.Paint.Align.CENTER
            labelPaint.textSize = 9.sp.toPx()
            for ((value, label) in ticks) {
                val x = left + width * position(value)
                labelPaint.color = if (value > 54f) RadiolaColors.warning.toArgb()
                    else RadiolaColors.secondaryText.toArgb()
                drawContext.canvas.nativeCanvas.drawText(label, x, labelY, labelPaint)
                drawLine(RadiolaColors.border, Offset(x, barTop - 3.dp.toPx()), Offset(x, barTop - 1.dp.toPx()), .75.dp.toPx())
            }
            val segments = 42
            val gap = 1.dp.toPx()
            val segmentWidth = maxOf(1f, (width - gap * (segments - 1)) / segments)
            for (index in 0 until segments) {
                val fraction = (index + 1f) / segments
                drawRoundRect(
                    if (!signalAvailable || position(level) < fraction) RadiolaColors.border.copy(alpha = .55f)
                    else if (fraction > position(54f)) RadiolaColors.warning else RadiolaColors.success,
                    Offset(left + index * (segmentWidth + gap), barTop), Size(segmentWidth, barHeight),
                    cornerRadius = CornerRadius(.6.dp.toPx())
                )
            }
            val cursorX = left + width * position(if (signalAvailable) level else 0f)
            drawRoundRect(RadiolaColors.text, Offset(cursorX - .75.dp.toPx(), barTop - 1.dp.toPx()),
                Size(1.5.dp.toPx(), barHeight + 2.dp.toPx()), CornerRadius(.75.dp.toPx()))
            val sqlX = left + width * position(squelch.thresholdDbfs + 90f)
            val sqlColor = if (!squelch.enabled) RadiolaColors.secondaryText.copy(alpha = 0.6f) else if (open) RadiolaColors.primary else RadiolaColors.text
            run {
            drawLine(sqlColor, Offset(sqlX, barTop - 3.dp.toPx()), Offset(sqlX, markerBottom), 1.5.dp.toPx())
            val triangle = Path().apply {
                moveTo(sqlX, barTop + barHeight + 1.dp.toPx())
                lineTo(sqlX - 4.5.dp.toPx(), markerBottom)
                lineTo(sqlX + 4.5.dp.toPx(), markerBottom)
                close()
            }
            drawPath(triangle, sqlColor)
            }
            }
            val readoutX = right + 21.dp.toPx()
            labelPaint.textAlign = android.graphics.Paint.Align.LEFT
            labelPaint.color = RadiolaColors.primary.toArgb()
            labelPaint.textSize = 12.sp.toPx()
            labelPaint.isFakeBoldText = true
            val readoutY = if (squelch.enabled) 12.dp.toPx()
                else (size.height - labelPaint.ascent() - labelPaint.descent()) / 2f
            if (signalAvailable && (level - 54f).roundToInt() > 10) {
                val prefix = "S9 "
                drawContext.canvas.nativeCanvas.drawText(prefix, readoutX, readoutY, labelPaint)
                val valueX = readoutX + labelPaint.measureText(prefix)
                labelPaint.color = RadiolaColors.adaptive(Color(0xFFC62828), Color(0xFFFF7373)).toArgb()
                drawContext.canvas.nativeCanvas.drawText(reading.removePrefix(prefix), valueX, readoutY, labelPaint)
            } else {
                drawContext.canvas.nativeCanvas.drawText(reading, readoutX, readoutY, labelPaint)
            }
            labelPaint.isFakeBoldText = false
            labelPaint.color = RadiolaColors.secondaryText.toArgb()
            labelPaint.textSize = 9.sp.toPx()
            if (squelch.enabled) {
                val detail = "SQL %.0f dB".format(Locale.US, squelch.thresholdDbfs)
                drawContext.canvas.nativeCanvas.drawText(detail, readoutX, size.height - 5.dp.toPx(), labelPaint)
            }
        }

    }
}

@Composable
internal fun UsbSignalMeter(
    signal: androidx.compose.runtime.State<Float>, squelch: com.example.sdr.receiver.ReceiverSquelch,
    open: Boolean, onSquelch: (com.example.sdr.receiver.ReceiverSquelch) -> Unit,
    modifier: Modifier = Modifier, analog: Boolean, inertia: com.example.sdr.platform.SignalMeterInertia,
) {
    SignalMeter({ signal.value }, squelch, open, onSquelch, modifier, analog = analog, inertia = inertia)
}
