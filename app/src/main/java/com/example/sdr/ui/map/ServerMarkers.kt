package com.example.sdr.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.example.sdr.receiver.ReceiverSource
import kotlin.math.ceil

/** Rasterize the six fixed-size symbols once per theme and density, independent of map zoom. */
internal class ServerMarkers(density: Density, border: Color, normal: Color, selected: Color) {
    private val radius = with(density) { ceil(6.dp.toPx()) }
    private val size = radius.toInt() * 2
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = border.toArgb()
    private val regular = symbols(normal)
    private val highlighted = symbols(selected)

    private fun symbols(color: Color) = listOf(ReceiverSource.WEB_SDR, ReceiverSource.OPEN_WEB_RX,
        ReceiverSource.KIWI_SDR).associateWith { source ->
        val bitmap = createBitmap(size, size)
        bitmap.density = Bitmap.DENSITY_NONE
        val canvas = Canvas(bitmap)
        canvas.translate(radius, radius)
        canvas.scale(radius / 6f, radius / 6f)
        paint.color = outline
        canvas.drawCircle(0f, 0f, 6f, paint)
        paint.color = color.toArgb()
        when (source) {
            ReceiverSource.KIWI_SDR -> canvas.drawPath(Path().apply {
                moveTo(0f, -5.3f)
                lineTo(4.6f, 2.65f)
                lineTo(-4.6f, 2.65f)
                close()
            }, paint)
            ReceiverSource.OPEN_WEB_RX -> canvas.drawRect(-3.6f, -3.6f, 3.6f, 3.6f, paint)
            else -> canvas.drawCircle(0f, 0f, 4f, paint)
        }
        paint.color = outline
        canvas.drawCircle(0f, 0f, 1.5f, paint)
        bitmap
    }

    fun draw(canvas: Canvas, source: ReceiverSource, active: Boolean, position: Offset) {
        val symbols = if (active) highlighted else regular
        canvas.drawBitmap(symbols.getValue(source), position.x - radius, position.y - radius, null)
    }
}
