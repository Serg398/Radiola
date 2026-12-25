package com.example.sdr.ui.receiver

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.LocalBand

/** Shared dimensions for RF-coordinate drawing and touch handling. */
internal object ReceiverPlotGeometry {
    val frequencyInset = 24.dp
    val axisTextSize = 10.sp
    val encoderWidth = 74.dp
    val encoderGap = 4.dp
    val encoderReserve = encoderWidth + encoderGap
    val headerHeight = 18.dp

    inline fun forEachVisibleBand(centerHz: Double, spanHz: Int, draw: (LocalBand, Float, Float) -> Unit) {
        if (spanHz <= 0) return
        val start = centerHz - spanHz / 2.0
        val end = start + spanHz
        for (band in LocalBand.entries) {
            val left = maxOf(start, band.range.first.toDouble())
            val right = minOf(end, band.range.last.toDouble())
            if (left < right) {
                draw(band, ((left - start) / spanHz).toFloat(), ((right - start) / spanHz).toFloat())
            }
        }
    }
}
