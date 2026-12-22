package com.example.sdr.ui.map

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import android.graphics.Paint
import android.graphics.RectF
import android.text.Html
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.openwebrx.OpenWebRxDirectory
import com.example.sdr.sources.websdr.WebSdrDirectory
import com.example.sdr.sources.websdr.WebSdrReceiver
import com.example.sdr.sources.websdr.WebSdrServerList
import com.example.sdr.ui.theme.LocalSystemDensity
import com.example.sdr.ui.theme.RadiolaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log2
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val MapInfoCardWidth = 210.dp
private const val ReceiverFocusZoom = 8f

/** Offline map rendered by the app from public-domain Natural Earth geometry. */
@Composable
internal fun WebSdrMap(
    modifier: Modifier = Modifier,
    selectedReceiverUrl: String? = null,
    source: ReceiverSource = ReceiverSource.WEB_SDR,
    onReceiverSelected: (WebSdrReceiver) -> Unit = {},
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var listMode by rememberSaveable { mutableStateOf(false) }
    var cities by remember { mutableStateOf<List<MapCity>>(emptyList()) }
    val cityPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT } }
    val cityOutline = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.DEFAULT
        style = Paint.Style.STROKE
        color = RadiolaColors.background.toArgb()
        strokeJoin = Paint.Join.ROUND
    } }
    LaunchedEffect(Unit) {
        cities = WebSdrMapAssets.cities(context)
    }

    val openWebRx = source == ReceiverSource.OPEN_WEB_RX
    val directory = remember { WebSdrDirectory(context.applicationContext) }
    var mapReceivers by remember(source) {
        mutableStateOf(if (openWebRx) listOf(OpenWebRxDirectory.defaultReceiver) else emptyList())
    }
    var loading by remember { mutableStateOf(true) }
    var directoryFailed by remember { mutableStateOf(false) }
    var cached by remember { mutableStateOf(false) }
    var updatedAt by remember { mutableLongStateOf(0L) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh, source) {
        loading = true
        directoryFailed = false
        try {
            val saved = withContext(Dispatchers.IO) { if (openWebRx) OpenWebRxDirectory.snapshot else directory.cached() }
            if (saved != null && updatedAt == 0L) {
                mapReceivers = saved.receivers; updatedAt = saved.updatedAt; cached = !openWebRx
            }
            if (refresh > 0 || saved == null || (!openWebRx && System.currentTimeMillis() - saved.updatedAt !in 0L..120_000L)) {
                val live = withContext(Dispatchers.IO) { if (openWebRx) OpenWebRxDirectory.fetch() else directory.fetch() }
                mapReceivers = live.receivers; updatedAt = live.updatedAt; cached = false
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { directoryFailed = true; cached = updatedAt != 0L }
        finally { loading = false }
    }
    var land by remember { mutableStateOf<List<Path>>(emptyList()) }
    var borders by remember { mutableStateOf<List<Path>>(emptyList()) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            land = WebSdrMapAssets.land(context)
            borders = WebSdrMapAssets.borders(context)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { loadFailed = true }
    }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    var showDetails by rememberSaveable { mutableStateOf(true) }
    var focusPending by rememberSaveable { mutableStateOf(openWebRx && selectedReceiverUrl != null) }
    val currentSelectionCallback by rememberUpdatedState(onReceiverSelected)
    fun selectReceiver(receiver: WebSdrReceiver?) {
        showDetails = receiver != null
        receiver?.let(currentSelectionCallback)
    }
    val selectedReceiver = remember(mapReceivers, selectedReceiverUrl) {
        mapReceivers.firstOrNull { it.url == selectedReceiverUrl }
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val warm = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    val density = LocalDensity.current
    val tapRadius = with(LocalSystemDensity.current) { 28.dp.toPx() }
    val labelSize = with(density) { 10.sp.toPx() }
    val labelGap = with(density) { 13.dp.toPx() }
    val labelSpacing = with(density) { 11.dp.toPx() }
    // Label collision layout covers the whole world. Rebuild it off the UI thread,
    // at discrete density levels; coordinates still follow the exact gesture scale.
    val labelLevel = kotlin.math.floor(log2(zoom) * 4f).toInt()
    val labels by produceState<List<CityLabel>>(emptyList(), cities, viewport, labelLevel,
        labelSize, labelGap, labelSpacing) {
        // Keep expensive density changes out of an ongoing pinch gesture.
        kotlinx.coroutines.delay(120)
        val layoutZoom = Math.pow(2.0, labelLevel / 4.0).toFloat()
        val unit = min(viewport.width / 360f, viewport.height / 180f) * layoutZoom
        value = withContext(Dispatchers.Default) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.DEFAULT
                textSize = labelSize
            }
            layoutCityLabels(cities, unit, 2f + 1.3f * log2(layoutZoom), paint, labelGap, labelSpacing)
        }
    }
    val landBounds = remember(land) { land.map { it.getBounds() } }
    val borderBounds = remember(borders) { borders.map { it.getBounds() } }
    fun point(receiver: WebSdrReceiver): Offset {
        val unit = min(viewport.width / 360f, viewport.height / 180f) * zoom
        return Offset(viewport.width / 2f + panX + receiver.lon * unit,
            viewport.height / 2f + panY - receiver.lat * unit)
    }
    fun transform(factor: Float, delta: Offset = Offset.Zero, anchor: Offset = Offset(viewport.width / 2f, viewport.height / 2f)) {
        focusPending = false
        val next = (zoom * factor).coerceIn(1f, 64f)
        val ratio = next / zoom
        val offset = anchor - Offset(viewport.width / 2f, viewport.height / 2f)
        val unit = min(viewport.width / 360f, viewport.height / 180f) * next
        val limitX = (unit * 180f - viewport.width / 2f).coerceAtLeast(0f)
        val limitY = (unit * 90f - viewport.height / 2f).coerceAtLeast(0f)
        panX = ((panX - offset.x) * ratio + offset.x + delta.x)
            .coerceIn(-limitX, limitX)
        panY = ((panY - offset.y) * ratio + offset.y + delta.y)
            .coerceIn(-limitY, limitY)
        zoom = next
    }
    // A saved receiver may only acquire coordinates after the directory has loaded.
    LaunchedEffect(focusPending, selectedReceiver, viewport, listMode) {
        val site = selectedReceiver ?: return@LaunchedEffect
        if (!focusPending || listMode || viewport.width == 0 || viewport.height == 0) return@LaunchedEffect
        val unit = min(viewport.width / 360f, viewport.height / 180f) * ReceiverFocusZoom
        val scale = ReceiverFocusZoom / zoom
        transform(scale, Offset(-site.lon * unit - panX * scale, site.lat * unit - panY * scale))
    }
    Box(modifier.clipToBounds().background(Brush.verticalGradient(listOf(RadiolaColors.adaptive(Color(0xFFEAF2FC), Color(0xFF111D24)), RadiolaColors.adaptive(Color(0xFFDFEBFA), Color(0xFF080F15)))))
        .border(1.dp, RadiolaColors.border, RoundedCornerShape(6.dp))) {
        if (!listMode) Canvas(Modifier.fillMaxSize().onSizeChanged { viewport = it }
            .pointerInput(Unit) { detectTransformGestures { centroid, pan, scale, _ -> transform(scale, pan, centroid) } }
            .pointerInput(tapRadius) { detectTapGestures(
                onDoubleTap = { transform(1.8f, anchor = it) },
                onTap = { tap ->
                    val receiver = mapReceivers.minByOrNull { (point(it) - tap).getDistance() }
                        ?.takeIf { (point(it) - tap).getDistance() < tapRadius }
                    selectReceiver(receiver)
                },
            ) }) {
            val unit = min(size.width / 360f, size.height / 180f) * zoom
            val center = Offset(size.width / 2f + panX, size.height / 2f + panY)
            val gridStep = when {
                zoom >= 32f -> 1
                zoom >= 12f -> 2
                zoom >= 5f -> 5
                zoom >= 2f -> 15
                else -> 30
            }
            for (lon in -180..180 step gridStep) {
                val x = center.x + lon * unit
                if (x in 0f..size.width) drawLine(RadiolaColors.adaptive(Color(0xFFCAD9EC), Color(0xFF223039)).copy(alpha = .55f),
                    Offset(x, 0f), Offset(x, size.height), 0.5.dp.toPx())
            }
            for (lat in -90..90 step gridStep) {
                val y = center.y - lat * unit
                if (y in 0f..size.height) drawLine(RadiolaColors.adaptive(Color(0xFFCAD9EC), Color(0xFF223039)).copy(alpha = .55f),
                    Offset(0f, y), Offset(size.width, y), 0.5.dp.toPx())
            }
            withTransform({ translate(center.x, center.y); scale(unit, unit, pivot = Offset.Zero) }) {
                val visible = androidx.compose.ui.geometry.Rect(
                    -center.x / unit, -center.y / unit,
                    (size.width - center.x) / unit, (size.height - center.y) / unit)
                    .inflate(4.dp.toPx() / unit)
                land.forEachIndexed { index, path ->
                    if (!landBounds[index].overlaps(visible)) return@forEachIndexed
                    drawPath(path, RadiolaColors.adaptive(Color(0xFFE0EAF6), Color(0xFF16232A)), style = Stroke(4.dp.toPx() / unit))
                    drawPath(path, RadiolaColors.adaptive(Color(0xFFD2E1F2), Color(0xFF26353A)))
                    drawPath(path, RadiolaColors.adaptive(Color(0xFFACBED5), Color(0xFF61706D)).copy(alpha = .65f), style = Stroke(0.6.dp.toPx() / unit))
                }
                borders.forEachIndexed { index, path ->
                    if (!borderBounds[index].overlaps(visible)) return@forEachIndexed
                    drawPath(path, RadiolaColors.adaptive(Color(0xFF8CA9CE), Color(0xFFAB9C80)).copy(alpha = .55f),
                        style = Stroke(0.65.dp.toPx() / unit))
                }
            }
            cityPaint.textSize = labelSize
            cityOutline.color = RadiolaColors.background.toArgb()
            cityPaint.color = RadiolaColors.text.toArgb()
            cityOutline.textSize = labelSize
            cityOutline.strokeWidth = 3.dp.toPx()
            labels.forEach { label ->
                val city = label.city
                val x = center.x + city.lon * unit
                val y = center.y - city.lat * unit
                val left = x + labelGap
                val top = y - labelSize / 2
                val textWidth = label.width
                // Cull only when both the point and its entire label are offscreen.
                // Visibility never depends on other labels, markers or map panels.
                val radius = 1.5.dp.toPx()
                if (maxOf(x + radius, left + textWidth + cityOutline.strokeWidth) < 0f ||
                    minOf(x - radius, left - cityOutline.strokeWidth) > size.width ||
                    maxOf(y + radius, top + labelSize + cityOutline.strokeWidth) < 0f ||
                    minOf(y - radius, top - cityOutline.strokeWidth) > size.height) return@forEach
                drawCircle(RadiolaColors.adaptive(Color(0xFF536E91), Color(0xFFADB5B1)), radius, Offset(x, y))
                val baseline = top - cityPaint.fontMetrics.ascent
                drawContext.canvas.nativeCanvas.drawText(city.name, left, baseline, cityOutline)
                drawContext.canvas.nativeCanvas.drawText(city.name, left, baseline, cityPaint)
            }
            mapReceivers.forEach { receiver ->
                val position = point(receiver)
                if (position.x < -30.dp.toPx() || position.y < -30.dp.toPx() || position.x > size.width + 30.dp.toPx() || position.y > size.height + 30.dp.toPx()) return@forEach
                val active = selectedReceiverUrl == receiver.url
                if (active) {
                    drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = .24f), Color.Transparent),
                        center = position, radius = 23.dp.toPx()), 23.dp.toPx(), position)
                    drawCircle(warm.copy(alpha = .7f), 10.dp.toPx(), position, style = Stroke(1.dp.toPx()))
                }
                drawCircle(RadiolaColors.adaptive(Color(0xFFFCFDFF), Color(0xFF0C151B)), 6.dp.toPx(), position)
                drawCircle(if (active) RadiolaColors.adaptive(Color(0xFF0046CF), Color(0xFFFFD59A)) else warm.copy(alpha = .9f), 4.dp.toPx(), position)
                drawCircle(RadiolaColors.adaptive(Color(0xFFFCFDFF), Color(0xFF0C151B)), 1.5.dp.toPx(), position)

            }
        }
        if (listMode) WebSdrServerList(mapReceivers, selectedReceiverUrl,
            onSelect = { selectReceiver(it); focusPending = true },
            modifier = Modifier.fillMaxSize().padding(top = 100.dp, start = 12.dp, end = 12.dp, bottom = 12.dp))
        TextButton(onClick = { listMode = !listMode },
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 56.dp)) {
            Text(if (listMode) stringResource(R.string.ui_map) else stringResource(R.string.ui_list), color = warm, fontSize = 10.sp)
        }
        Column(Modifier.align(Alignment.TopStart).padding(12.dp).width(MapInfoCardWidth),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth()
                .background(RadiolaColors.adaptive(Color(0xF2FCFDFF), Color(0xE60C1013)), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (openWebRx) "OPENWEBRX" else "WEBSDR", color = warm, fontSize = 12.sp,
                            lineHeight = 14.sp, letterSpacing = 2.sp, maxLines = 1)
                        if (cached && !loading && !directoryFailed && !loadFailed) {
                            Text(stringResource(R.string.ui_saved), color = muted, fontSize = 10.sp,
                                lineHeight = 12.sp, maxLines = 1)
                        }
                    }
                    val time = remember(updatedAt, locale) {
                        if (updatedAt > 0) SimpleDateFormat("dd.MM HH:mm", locale).format(Date(updatedAt)) else null
                    }
                    Text(when {
                        loadFailed -> stringResource(R.string.ui_map_unavailable)
                        loading -> stringResource(R.string.ui_loading_receivers)
                        directoryFailed && openWebRx && !cached -> stringResource(R.string.ui_directory_unavailable)
                        directoryFailed && mapReceivers.isEmpty() -> stringResource(R.string.ui_load_receivers_failed)
                        directoryFailed -> stringResource(R.string.ui_update_failed_saved, mapReceivers.size)
                        else -> listOfNotNull(stringResource(R.string.ui_receiver_count, mapReceivers.size), time).joinToString(" · ")
                    }, color = if (directoryFailed || loadFailed) RadiolaColors.warning else muted,
                        fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = { refresh++ },
                    enabled = !loading,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.widthIn(min = 48.dp).height(32.dp)
                ) {
                    Text(stringResource(R.string.ui_refresh), color = if (loading) muted else warm,
                        fontSize = 11.sp, maxLines = 1)
                }
            }
            if (!listMode && showDetails) selectedReceiver?.let { receiver ->
                val receiverName = Html.fromHtml(receiver.name, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                val location = Html.fromHtml(receiver.location, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                Column(Modifier.fillMaxWidth()
                    .background(RadiolaColors.adaptive(Color(0xF5FCFDFF), Color(0xF5151719)), RoundedCornerShape(6.dp))
                    .border(1.dp, RadiolaColors.border, RoundedCornerShape(6.dp))) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(receiverName, color = warm, fontSize = 12.sp, lineHeight = 15.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val details = listOfNotNull(location.takeIf { it.isNotBlank() && !it.equals(receiverName, ignoreCase = true) },
                            receiver.users?.let { stringResource(R.string.ui_listener_count, it) }).joinToString(" · ")
                        if (details.isNotBlank()) Text(details, color = RadiolaColors.text, fontSize = 11.sp,
                            lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(receiver.url, color = muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (receiver.bands.isNotEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp)
                            .background(RadiolaColors.border.copy(alpha = .6f)))
                        key(receiver.url) {
                            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                                .padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                receiver.bands.forEach { band ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(String.format(Locale.US, "%.3f–%.3f %s", band.lowMHz, band.highMHz, stringResource(R.string.ui_mhz)),
                                            color = RadiolaColors.text, fontSize = 11.sp, lineHeight = 14.sp)
                                        if (band.antenna.isNotBlank()) Text(Html.fromHtml(band.antenna, Html.FROM_HTML_MODE_LEGACY)
                                            .toString().trim(), color = muted, fontSize = 10.sp, lineHeight = 13.sp,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!listMode) Column(Modifier.align(Alignment.TopEnd).padding(12.dp)
            .background(RadiolaColors.adaptive(Color(0xF5FCFDFF), Color(0xF5151719)), RoundedCornerShape(5.dp))) {
            TextButton(onClick = { transform(1.5f) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(36.dp)) {
                Text("+", color = warm, fontSize = 22.sp)
            }
            TextButton(onClick = { transform(1 / 1.5f) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(36.dp)) {
                Text("−", color = warm, fontSize = 22.sp)
            }
            TextButton(onClick = { focusPending = false; zoom = 1f; panX = 0f; panY = 0f }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(36.dp)) {
                Text("↺", color = warm, fontSize = 20.sp)
            }
        }
        Text("Natural Earth", color = muted, fontSize = 9.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp))
    }
}

private data class CityLabel(val city: MapCity, val width: Float)

/** Resolve density in world coordinates; panning and viewport clipping never change this selection. */
private suspend fun layoutCityLabels(cities: List<MapCity>, unit: Float, level: Float,
    paint: Paint, gap: Float, spacing: Float): List<CityLabel> {
    if (unit <= 0f) return emptyList()
    val coroutineContext = currentCoroutineContext()
    val cellSize = paint.textSize * 6f
    val cells = HashMap<Pair<Int, Int>, MutableList<RectF>>()
    return buildList {
        for (city in cities) {
            coroutineContext.ensureActive()
            if (city.minZoom > level) continue
            val width = paint.measureText(city.name)
            val left = city.lon * unit + gap
            val top = -city.lat * unit - paint.textSize / 2
            val bounds = RectF(left - spacing, top - spacing / 2,
                left + width + spacing, top + paint.textSize + spacing / 2)
            val xs = kotlin.math.floor(bounds.left / cellSize).toInt()..kotlin.math.floor(bounds.right / cellSize).toInt()
            val ys = kotlin.math.floor(bounds.top / cellSize).toInt()..kotlin.math.floor(bounds.bottom / cellSize).toInt()
            if (xs.any { x -> ys.any { y -> cells[x to y]?.any { RectF.intersects(it, bounds) } == true } }) continue
            for (x in xs) for (y in ys) cells.getOrPut(x to y) { mutableListOf() }.add(bounds)
            add(CityLabel(city, width))
        }
    }
}
