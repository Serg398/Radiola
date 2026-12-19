package com.example.sdr.ui.receiver

import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.receiver.scaledBin
import com.example.sdr.telemetry.RenderTimings

/** Full-band color cache: each historical row is positioned by its own RF coordinates. */
@android.annotation.SuppressLint("ViewConstructor") // Requires the session-owned history; created by AndroidView.
class WaterfallView(
    context: Context,
    private val history: WaterfallHistory,
    private val minimumRenderWidth: Int = 1024,
    private val separateSurface: Boolean = false,
) : FrameLayout(context) {
    private var surfaceReady = false
    private val surface = if (separateSurface) SurfaceView(context) else null
    private val historyListener: () -> Unit = { refresh() }
    private var renderPosted = false
    private val render = Runnable {
        renderPosted = false
        renderSurface()
    }

    private fun requestRender() {
        if (!separateSurface) { invalidate(); return }
        if (surfaceReady && isAttachedToWindow && !renderPosted) {
            renderPosted = true
            postOnAnimation(render)
        }
    }

    init {
        setWillNotDraw(separateSurface)
        surface?.let { child ->
            addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            child.holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    surfaceReady = true
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    refresh()
                    requestRender()
                }
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    surfaceReady = false
                }
            })
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (separateSurface) history.addListener(historyListener)
    }

    override fun onDetachedFromWindow() {
        history.removeListener(historyListener)
        removeCallbacks(render)
        renderPosted = false
        super.onDetachedFromWindow()
    }

    // Main-thread publication keeps the history and bitmap under a single owner.
    private fun renderSurface() {
        val holder = surface?.holder ?: return
        if (!surfaceReady || !holder.surface.isValid || width == 0 || height == 0) return
        val canvas = holder.lockHardwareCanvas()
        try {
            drawWaterfall(canvas)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    // Keep the full FFT in history. Limit the GPU texture to 5 MiB at 160 rows.
    private val maximumWidth = minOf(history.binCount, 8192)
    private val minimumWidth = minimumRenderWidth.coerceIn(1, maximumWidth)
    private var renderWidth = minimumWidth
    private val firstBin = IntArray(history.capacity)
    private val cachedBins = IntArray(history.capacity) { history.binCount }
    private var viewportChanged = false
    private var pixels = IntArray(renderWidth)
    private var bitmap = createBitmap(renderWidth, history.capacity, Bitmap.Config.ARGB_8888)
    private val paint = Paint().apply { isFilterBitmap = false }
    private var cachedRevision = -1L
    private val defaultRange = DisplayLevels.defaultWaterfall
    private var displayRange: DisplayDbRange? = null
    private val rowLow = FloatArray(history.capacity) { defaultRange.low }
    private val rowHigh = FloatArray(history.capacity) { defaultRange.high }
    private var assignedRevision = 0L
    internal fun setDisplayRange(range: DisplayDbRange?) {
        if ((displayRange == null) != (range == null)) {
            rowLow.fill(range?.low ?: defaultRange.low); rowHigh.fill(range?.high ?: defaultRange.high)
            cachedRevision = -1
        }
        displayRange = range
    }
    private var tuningFrequencyHz = 0L
    private var visibleSpanHz = 2_400_000
    private val sourceRect = Rect()
    private val destinationRect = RectF()
    private val coolPalette = IntArray(256) { index ->
        val t = index / 255f
        when {
            t < 0.35f -> Color.rgb(1, (10 + t * 105).toInt(), (54 + t * 530).toInt().coerceAtMost(255))
            t < 0.67f -> Color.rgb(((t - 0.35f) * 210).toInt(), (47 + (t - 0.35f) * 550).toInt().coerceAtMost(255), 255)
            else -> Color.rgb((67 + (t - 0.67f) * 570).toInt().coerceAtMost(255), 255, (255 - (t - 0.67f) * 730).toInt().coerceAtLeast(0))
        }
    }
    private val warmPalette = run {
        val stops = intArrayOf(0xFF111416.toInt(), 0xFF292622.toInt(), 0xFF62482D.toInt(),
            0xFFAF7738.toInt(), 0xFFE8B36A.toInt(), 0xFFFFF3D4.toInt())
        IntArray(256) { index ->
            val position = index / 255f * (stops.size - 1)
            val segment = position.toInt().coerceAtMost(stops.size - 2)
            val fraction = position - segment
            val low = stops[segment]; val high = stops[segment + 1]
            Color.rgb(
                (Color.red(low) + (Color.red(high) - Color.red(low)) * fraction).toInt(),
                (Color.green(low) + (Color.green(high) - Color.green(low)) * fraction).toInt(),
                (Color.blue(low) + (Color.blue(high) - Color.blue(low)) * fraction).toInt())
        }
    }
    private val monochromePalette = IntArray(256) { index -> Color.rgb(index, index, index) }
    private val neonPalette = IntArray(256) { index ->
        val t = index / 255f
        when {
            t < .4f -> Color.rgb(0, (t * 60).toInt(), (t * 270).toInt())
            t < .8f -> {
                val s = (t - .4f) / .4f
                Color.rgb((s * 35).toInt(), (24 + s * 132).toInt(), (108 + s * 147).toInt())
            }
            else -> {
                val s = (t - .8f) / .2f
                Color.rgb((35 + s * 205).toInt().coerceIn(0, 255),
                    (156 + s * 94).toInt().coerceIn(0, 255), 255)
            }
        }
    }
    private var palette = coolPalette
    internal fun setPalette(theme: com.example.sdr.platform.WaterfallTheme) {
        val colors = when (theme) {
            com.example.sdr.platform.WaterfallTheme.MONOCHROME -> monochromePalette
            com.example.sdr.platform.WaterfallTheme.AMBER -> warmPalette
            com.example.sdr.platform.WaterfallTheme.NEON -> neonPalette
            else -> coolPalette
        }
        if (palette === colors) return
        palette = colors
        bitmap.eraseColor(palette[0])
        cachedRevision = -1
    }
    init { bitmap.eraseColor(palette[0]) }
    fun setTuning(frequencyHz: Long, spanHz: Int) {
        if (tuningFrequencyHz == frequencyHz && visibleSpanHz == spanHz) return
        tuningFrequencyHz = frequencyHz
        visibleSpanHz = spanHz.coerceAtLeast(1)
        viewportChanged = history.binCount > maximumWidth
        refresh()
        requestRender()
    }
    fun refresh() {
        val started = System.nanoTime()
        val newRows = minOf(history.size.toLong(), history.revision - assignedRevision).toInt()
        for (age in 0 until newRows) {
            val row = history.rowAtAge(age)
            rowLow[row] = displayRange?.low ?: defaultRange.low
            rowHigh[row] = displayRange?.high ?: defaultRange.high
        }
        assignedRevision = history.revision
        // Cache sufficient resolution for the zoom while retaining the complete captured band.
        val minimum = minimumWidth
        val wanted = (minimum.toLong() * history.latestSpanHz / visibleSpanHz).coerceIn(minimum.toLong(), maximumWidth.toLong()).toInt()
        var width = minimum
        while (width < wanted) width *= 2
        width = minOf(width, maximumWidth)
        // Avoid bitmap allocation churn when a pinch oscillates around a resolution boundary.
        if (width < renderWidth && visibleSpanHz < history.latestSpanHz && wanted > renderWidth * .48) width = renderWidth
        if (width != renderWidth) {
            renderWidth = width; pixels = IntArray(width)
            bitmap = createBitmap(width, history.capacity, Bitmap.Config.ARGB_8888).apply { eraseColor(palette[0]) }
            cachedRevision = -1
        }
        if (cachedRevision == history.revision && !viewportChanged) return
        val rows = if (cachedRevision < 0) history.size else minOf(history.size.toLong(), history.revision - cachedRevision).toInt()
        for (age in 0 until (if (viewportChanged) history.size else rows)) {
            val row = history.rowAtAge(age)
            val moved = history.binCount > maximumWidth && updateWindow(row)
            if (moved || age < rows) renderRow(row)
        }
        viewportChanged = false
        cachedRevision = history.revision
        RenderTimings.cache.record(System.nanoTime() - started)
        requestRender()
    }

    // Wide OpenWebRX FFTs exceed the texture limit. At high zoom cache an overscanned
    // slice of the original bins so nearby signals remain distinguishable while panning.
    private fun updateWindow(row: Int): Boolean {
        val visible = visibleSpanHz.toDouble() * history.binCount / history.spanAt(row)
        var count = history.binCount
        while (count > renderWidth && count >= visible * 3) count = maxOf(renderWidth, count / 2)
        val center = history.binAtFrequency(row, tuningFrequencyHz.toDouble())
        val first = firstBin[row]
        if (cachedBins[row] == count &&
            (first == 0 || first <= center - visible / 2) &&
            (first + count == history.binCount || first + count >= center + visible / 2)) return false
        firstBin[row] = (center - count / 2).toInt().coerceIn(0, history.binCount - count)
        cachedBins[row] = count
        return true
    }

    private fun renderRow(row: Int) {
        val low = if (displayRange == null) defaultRange.low else rowLow[row]
        val high = if (displayRange == null) defaultRange.high else rowHigh[row]
        val scale = 255f / (high - low)
        val offset = firstBin[row]
        val count = cachedBins[row]
        var first = offset
        for (x in 0 until renderWidth) {
            val end = offset + scaledBin(x + 1, count, renderWidth)
            var peak = history.dbAt(row, first)
            for (bin in first + 1 until end) peak = maxOf(peak, history.dbAt(row, bin))
            pixels[x] = palette[((peak - low) * scale).toInt().coerceIn(0, 255)]
            first = end
        }
        bitmap.setPixels(pixels, 0, renderWidth, 0, row, renderWidth, 1)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!separateSurface) drawWaterfall(canvas)
    }

    private fun drawWaterfall(canvas: Canvas) {
        val started = System.nanoTime()
        canvas.withClip(0, 0, width, height) {
            canvas.drawColor(palette[0])
            val rowHeight = maxOf(1, (height + history.capacity - 1) / history.capacity)
            var age = 0
            while (age < history.size && age * rowHeight < height) {
                val row = history.rowAtAge(age)
                val center = history.centerAt(row)
                val span = history.spanAt(row)
                var rows = 1
                while (age + rows < history.size && row + rows < history.capacity &&
                    history.centerAt(row + rows) == center && history.spanAt(row + rows) == span &&
                    firstBin[row + rows] == firstBin[row] && cachedBins[row + rows] == cachedBins[row]) rows++
                val fullLeft = history.imageLeftFraction(row, tuningFrequencyHz.toDouble(), visibleSpanHz) * width
                val binWidth = span.toDouble() * width / visibleSpanHz / history.binCount
                val left = (fullLeft + firstBin[row] * binWidth).toFloat()
                val imageWidth = (cachedBins[row] * binWidth).toFloat()
                if (left < width && left + imageWidth > 0) {
                    sourceRect.set(0, row, renderWidth, row + rows)
                    destinationRect.set(left, (age * rowHeight).toFloat(), left + imageWidth, ((age + rows) * rowHeight).toFloat())
                    canvas.drawBitmap(bitmap, sourceRect, destinationRect, paint)
                }
                age += rows
            }
        }
        RenderTimings.waterfall.record(System.nanoTime() - started)
    }
}
