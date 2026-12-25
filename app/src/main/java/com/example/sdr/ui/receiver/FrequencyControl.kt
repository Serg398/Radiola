package com.example.sdr.ui.receiver

import com.example.sdr.ui.localization.receiverMessage
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import com.example.sdr.ui.tuningWheel
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.TuningStep
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale

private val FavoriteStarWidth = 32.dp
private val FrequencyGap = 2.dp
private val FrequencyUnitRowHeight = 18.dp
private val ActionOuterPadding = ReceiverHeaderHeight / 2 - FrequencyUnitRowHeight
private val FrequencyStyle = TextStyle(
    fontSize = 52.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum",
    lineHeight = 1.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
private val RoundingStyle = TextStyle(fontSize = 13.sp, lineHeight = 16.sp)

@Composable
internal fun FrequencyControl(
    tunedHz: Long, activeInput: String, editingFrequency: Boolean,
    changeInput: (String) -> Unit, applyInput: () -> Boolean,
    receiving: Boolean, mode: String,
    onEditingChange: (Boolean) -> Unit, step: (Long) -> Unit, modifier: Modifier = Modifier, inputError: String? = null, tuningStep: TuningStep = TuningStep.AUTO, favorite: Boolean = false, favoriteEnabled: Boolean = true, onFavorite: () -> Unit = {}, onRemoveFavorite: () -> Unit = {},
) {
    val textMeasurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val paddedFrequency = String.format(Locale.US, "%d.%03d.%03d.%03d", tunedHz / 1_000_000_000,
            tunedHz / 1_000_000 % 1_000, tunedHz / 1_000 % 1_000, tunedHz % 1_000)
        val firstDigit = paddedFrequency.indexOfFirst { it in '1'..'9' }.let { if (it < 0) paddedFrequency.lastIndex else it }
        val frequencyLabel = buildAnnotatedString {
            withStyle(SpanStyle(color = RadiolaColors.secondaryText.copy(alpha = .25f))) {
                append(paddedFrequency.take(firstDigit))
            }
            append(paddedFrequency.drop(firstDigit))
        }
        // Fixed-width digits keep the readout stable while tuning.
        val reference = remember(textMeasurer) {
            textMeasurer.measure("0.000.000.000", FrequencyStyle, softWrap = false).size
        }
        val roundingHz = tuningStep.fixedHz ?: 1_000L
        val snapLabel = "\u2248${tuningStep.shortLabel(roundingHz)}"
        val roundDescription = stringResource(R.string.ui_round_frequency, tuningStep.shortLabel(roundingHz))
        val snapLayout = remember(textMeasurer, snapLabel) {
            textMeasurer.measure(snapLabel, RoundingStyle, softWrap = false)
        }
        val unitsWidth = if (editingFrequency) 32.dp else maxOf(32.dp, with(LocalDensity.current) { snapLayout.size.width.toDp() } + 2.dp)
        val starSize = (maxWidth * .065f).coerceIn(20.dp, 26.dp) - 3.dp
        val available = maxWidth - unitsWidth - FavoriteStarWidth - FrequencyGap * 2
        val density = LocalDensity.current
        val scale = with(density) {
            minOf(1f, available.toPx() * .99f / reference.width, maxHeight.toPx() / reference.height).coerceAtLeast(.1f)
        }
        val frequencyFontSize = FrequencyStyle.fontSize * scale
        Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FrequencyGap)
        ) {
            if (editingFrequency) {
                Column(Modifier.weight(1f)) {
                    BasicTextField(
                        value = activeInput,
                        onValueChange = changeInput,
                        modifier = Modifier,
                        singleLine = true,
                        textStyle = FrequencyStyle.copy(color = RadiolaColors.text, fontSize = if (inputError == null) frequencyFontSize else frequencyFontSize * .8f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        cursorBrush = SolidColor(RadiolaColors.primary)
                    )
                    inputError?.let { Text(receiverMessage(it), color = RadiolaColors.warning, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1) }
                }
                Text("✓", Modifier.clickable { if (applyInput()) onEditingChange(false) }, color = RadiolaColors.primary, fontSize = 36.sp)
            } else {
                var digitLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                var pressedDigit by remember { mutableStateOf<Rect?>(null) }
                val digitStep by rememberUpdatedState(step)
                fun TextLayoutResult.digitAt(x: Float): Int? {
                    return paddedFrequency.indices.firstOrNull { index ->
                        val bounds = getBoundingBox(index)
                        x >= bounds.left && x < bounds.right
                    }
                }
                Text(
                    frequencyLabel,
                    Modifier.drawBehind {
                        pressedDigit?.let { bounds ->
                            drawRoundRect(RadiolaColors.primary.copy(alpha = .12f), bounds.topLeft, bounds.size,
                                CornerRadius(4.dp.toPx()))
                        }
                    }.tuningWheel(stepAt = { point ->
                        digitLayout?.digitAt(point.x)?.let { frequencyDigitStep(paddedFrequency, it) }
                    }, onStep = step).pointerInput(paddedFrequency) {
                        detectTapGestures(
                            onPress = { point ->
                                val layout = digitLayout
                                val index = layout?.digitAt(point.x)
                                if (index != null && frequencyDigitStep(paddedFrequency, index) != null) {
                                    val bounds = layout.getBoundingBox(index)
                                    val top = if (point.y < size.height / 2f) 0f else size.height / 2f
                                    pressedDigit = Rect(bounds.left, top, bounds.right, top + size.height / 2f)
                                }
                                try { tryAwaitRelease() } finally { pressedDigit = null }
                            },
                            onLongPress = { onEditingChange(true) },
                            onTap = { point ->
                                val index = digitLayout?.digitAt(point.x) ?: return@detectTapGestures
                                val delta = frequencyDigitStep(paddedFrequency, index) ?: return@detectTapGestures
                                digitStep(if (point.y < size.height / 2f) delta else -delta)
                            },
                        )
                    },
                    onTextLayout = { digitLayout = it },
                    color = RadiolaColors.text, fontSize = frequencyFontSize, style = FrequencyStyle,
                    maxLines = 1, softWrap = false,
                )
            }
            Column(Modifier.width(unitsWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!editingFrequency) {
                    val snapDeltaHz = ((tunedHz + roundingHz / 2) / roundingHz) * roundingHz - tunedHz
                    val canSnap = snapDeltaHz != 0L
                    Box(
                        Modifier.fillMaxWidth().height(FrequencyUnitRowHeight)
                            .semantics { contentDescription = roundDescription }
                            .clickable(enabled = canSnap) { step(snapDeltaHz) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            snapLabel,
                            color = if (canSnap) RadiolaColors.primary else RadiolaColors.secondaryText.copy(alpha = .5f),
                            style = RoundingStyle,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
                Box(Modifier.height(FrequencyUnitRowHeight), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.ui_mhz), color = RadiolaColors.secondaryText, fontSize = 11.sp,
                        lineHeight = 14.sp, maxLines = 1, softWrap = false)
                }
            }
            if (!editingFrequency) {
                Column(Modifier.width(FavoriteStarWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                    FavoriteStar(favorite, favoriteEnabled, tunedHz, onFavorite, onRemoveFavorite, starSize,
                        baselineFromCenter = snapLayout.firstBaseline - snapLayout.size.height / 2f)
                    RecordButton(receiving, tunedHz, mode, ActionOuterPadding, FrequencyUnitRowHeight)
                }
            }
        }
    }
}

/** A real one-second hold; release before the deadline remains a normal tap. */
@Composable
private fun FavoriteStar(
    favorite: Boolean, enabled: Boolean, frequencyHz: Long,
    onClick: () -> Unit, onRemove: () -> Unit, iconSize: Dp, baselineFromCenter: Float,
) {
    val click by rememberUpdatedState(onClick)
    val remove by rememberUpdatedState(onRemove)
    val haptic = LocalHapticFeedback.current
    val actionDescription = stringResource(if (favorite) R.string.ui_edit_favorite_access else R.string.ui_add_favorite)
    val deleteDescription = stringResource(R.string.ui_delete_favorite_access)
    var pressed by remember { mutableStateOf(false) }
    val tint = if (favorite || pressed) RadiolaColors.primary else RadiolaColors.secondaryText
    Box(Modifier.fillMaxWidth()
        .semantics {
            role = Role.Button
            contentDescription = actionDescription
            if (enabled) onClick { click(); true }
            if (enabled && favorite) onLongClick(deleteDescription) { remove(); true }
        }
        .pointerInput(favorite, enabled, frequencyHz) {
            if (!enabled) return@pointerInput
            var held = false
            detectTapGestures(
                onPress = {
                    held = false
                    pressed = true
                    try {
                        val released = withTimeoutOrNull(1_000) { tryAwaitRelease() }
                        if (released == null) {
                            held = true
                            if (favorite) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                remove()
                            }
                            tryAwaitRelease()
                        }
                    } finally { pressed = false }
                },
                onTap = { if (!held) click() },
            )
        }.padding(top = ActionOuterPadding).height(FrequencyUnitRowHeight), contentAlignment = Alignment.Center) {
        Spacer(Modifier.requiredSize(iconSize).drawWithCache {
            val u = size.minDimension / 24f
            val star = Path().apply {
                moveTo(12f * u, 2f * u)
                lineTo(15.25f * u, 8.6f * u)
                lineTo(22.5f * u, 9.65f * u)
                lineTo(17.25f * u, 14.8f * u)
                lineTo(18.5f * u, 22f * u)
                lineTo(12f * u, 18.6f * u)
                lineTo(5.5f * u, 22f * u)
                lineTo(6.75f * u, 14.8f * u)
                lineTo(1.5f * u, 9.65f * u)
                lineTo(8.75f * u, 8.6f * u)
                close()
            }
            val outline = Stroke(1.6f * u, join = StrokeJoin.Round)
            // Align the bottom tips, including their rounded stroke, with the rounding label.
            val bottom = star.getBounds().bottom + outline.width / 2
            star.translate(Offset(0f, size.height / 2 + baselineFromCenter - bottom))
            val color = if (favorite || enabled) tint else tint.copy(alpha = .4f)
            onDrawBehind {
                if (favorite) drawPath(star, color)
                drawPath(star, color, style = outline)
            }
        })
    }
}
