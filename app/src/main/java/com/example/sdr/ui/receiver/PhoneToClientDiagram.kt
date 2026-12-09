package com.example.sdr.ui.receiver

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.ui.theme.RadiolaColors as C
import kotlin.math.min

/** Animation state is read only during drawing; hidden/stopped servers schedule no frames. */
@Composable
internal fun PhoneToClientDiagram(running: Boolean, modifier: Modifier = Modifier) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val animate = running && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val progress: State<Float> = if (animate) {
        rememberInfiniteTransition(label = "IQ transfer").animateFloat(0f, 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "IQ packets")
    } else remember { mutableFloatStateOf(0f) }
    val outline = C.secondaryText.copy(alpha = .65f)
    val accent = C.primary.copy(alpha = if (running) .9f else .4f)
    val description = stringResource(R.string.ui_tcp_transfer_diagram)
    val outlineStroke = remember { Stroke(1.7f) }
    val spectrumStroke = remember { Stroke(1.4f, cap = StrokeCap.Round) }
    val dashed = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 6f)) }
    val spectrum = remember { Path().apply {
        moveTo(20f, 67f); lineTo(27f, 67f); lineTo(30f, 59f)
        lineTo(33f, 65f); lineTo(38f, 43f); lineTo(42f, 65f)
        lineTo(46f, 57f); lineTo(49f, 67f); lineTo(54f, 67f)
    } }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize().semantics { contentDescription = description }) {
            val frameProgress = progress.value
            val unit = min(size.width / 360f, size.height / 120f)
            withTransform({
                translate((size.width - 360 * unit) / 2, (size.height - 120 * unit) / 2)
                scale(unit, unit, Offset.Zero)
            }) {
                drawRoundRect(outline, Offset(12f, 12f), Size(50f, 88f), CornerRadius(8f), style = outlineStroke)
                drawRoundRect(outline, Offset(30f, 19f), Size(14f, 2f), CornerRadius(1f))
                drawRoundRect(outline, Offset(30f, 92f), Size(14f, 2f), CornerRadius(1f))
                drawPath(spectrum, accent, style = spectrumStroke)

                drawLine(accent.copy(alpha = accent.alpha * .4f), Offset(83f, 56f), Offset(252f, 56f),
                    strokeWidth = 1.5f, pathEffect = dashed)
                repeat(3) { index ->
                    val phase = (frameProgress + index / 3f) % 1f
                    val x = if (animate) 85f + phase * 143f else 111f + index * 40f
                    val opacity = if (animate) min(phase * 6, (1 - phase) * 6).coerceIn(0f, 1f) else .4f + index * .3f
                    drawRoundRect(accent.copy(alpha = accent.alpha * opacity),
                        Offset(x, 53.5f), Size(8f, 5f), CornerRadius(1.5f))
                }
                drawLine(accent, Offset(235f, 56f), Offset(252f, 56f), 1.7f, StrokeCap.Round)
                drawLine(accent, Offset(246f, 50f), Offset(252f, 56f), 1.7f, StrokeCap.Round)
                drawLine(accent, Offset(246f, 62f), Offset(252f, 56f), 1.7f, StrokeCap.Round)

                drawRoundRect(outline, Offset(278f, 28f), Size(70f, 48f), CornerRadius(4f), style = outlineStroke)
                drawLine(outline, Offset(284f, 68f), Offset(342f, 68f), 1.2f)
                drawLine(outline, Offset(313f, 76f), Offset(313f, 90f), 1.7f, StrokeCap.Round)
                drawLine(outline, Offset(297f, 90f), Offset(329f, 90f), 1.7f, StrokeCap.Round)
            }
        }
        Text("IQ", color = C.secondaryText, fontSize = 10.sp, letterSpacing = 2.sp,
            modifier = Modifier.offset(y = (-22).dp))
    }
}
