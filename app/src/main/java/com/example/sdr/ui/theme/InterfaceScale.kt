package com.example.sdr.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import com.example.sdr.platform.interfaceScalePercentages

// Auto leaves some space around the frequency. Manual zoom can use that margin.
private const val RECEIVER_WIDTH_DP = 840f
private const val MIN_TOOLBAR_WIDTH_DP = 760f

internal fun maxScalePercent(widthDp: Float): Int {
    if (widthDp <= 0f) return interfaceScalePercentages.last
    return interfaceScalePercentages.lastOrNull { widthDp * 100 >= it * MIN_TOOLBAR_WIDTH_DP }
        ?: interfaceScalePercentages.first
}

internal fun interfaceScale(widthDp: Float, percent: Int? = null): Float = when {
    percent != null -> percent.coerceAtMost(maxScalePercent(widthDp)) / 100f
    widthDp <= 0f -> 1f
    else -> (widthDp / RECEIVER_WIDTH_DP).coerceIn(interfaceScalePercentages.first / 100f, 1f)
}

// Touch tolerances and separate Android windows keep the system density.
internal val LocalSystemDensity = compositionLocalWithComputedDefaultOf { LocalDensity.currentValue }

@Composable
internal fun systemWindowWidthDp(): Float =
    LocalWindowInfo.current.containerSize.width / LocalSystemDensity.current.density

@Composable
internal fun ReceiverScale(percent: Int?, content: @Composable () -> Unit) {
    val original = LocalDensity.current
    val scale = interfaceScale(systemWindowWidthDp(), percent)
    val scaled = remember(original, scale) {
        if (scale == 1f) original else Density(original.density * scale, original.fontScale)
    }
    CompositionLocalProvider(LocalSystemDensity provides original, LocalDensity provides scaled, content = content)
}
