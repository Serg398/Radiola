package com.example.sdr.ui.map

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import android.graphics.Paint
import android.graphics.RectF
import android.text.Html
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import com.example.sdr.ui.panAndZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.openwebrx.OpenWebRxDirectory
import com.example.sdr.sources.websdr.ServerFavorites
import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.sources.websdr.ServerHeart
import com.example.sdr.sources.websdr.drawServerHeart
import com.example.sdr.sources.websdr.WebSdrDirectory
import com.example.sdr.sources.websdr.WebSdrReceiver
import com.example.sdr.sources.websdr.WebSdrServerList
import com.example.sdr.ui.theme.LocalSystemDensity
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale
import kotlin.math.log2
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val MapBarHeight = 26.dp
private val mapPanelColor get() = RadiolaColors.surface.copy(alpha = .78f)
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
    val favorites = remember(source) { ServerFavorites(context.applicationContext, source) }
    var favoritesOnly by rememberSaveable(source) { mutableStateOf(false) }
    val allListState = rememberLazyListState()
    fun toggleFavorite(url: String) {
        // Keep the pinned group visible at the top, but preserve the anchor further down.
        if (allListState.firstVisibleItemIndex == 0) allListState.requestScrollToItem(0)
        favorites.toggle(url)
    }
    val favoriteListState = rememberLazyListState()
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
    var directoryReceivers by remember(source) {
        mutableStateOf(if (openWebRx) listOf(OpenWebRxDirectory.defaultReceiver) else emptyList())
    }
    var loading by remember { mutableStateOf(true) }
    var directoryFailed by remember { mutableStateOf(false) }
    var updatedAt by remember { mutableLongStateOf(0L) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh, source) {
        loading = true
        directoryFailed = false
        try {
            val saved = withContext(Dispatchers.IO) { if (openWebRx) OpenWebRxDirectory.snapshot else directory.cached() }
            if (saved != null && updatedAt == 0L) {
                directoryReceivers = saved.receivers; updatedAt = saved.updatedAt
            }
            if (refresh > 0 || saved == null || (!openWebRx && System.currentTimeMillis() - saved.updatedAt !in 0L..120_000L)) {
                val live = withContext(Dispatchers.IO) { if (openWebRx) OpenWebRxDirectory.fetch() else directory.fetch() }
                directoryReceivers = live.receivers; updatedAt = live.updatedAt
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { directoryFailed = true }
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
    val groups = remember(directoryReceivers, favorites.urls) { ServerGroups(directoryReceivers, favorites.urls) }
    val mapReceivers = if (favoritesOnly) groups.favorites else groups.ordered
    val selectedReceiver = remember(mapReceivers, selectedReceiverUrl) {
        mapReceivers.firstOrNull { it.url == selectedReceiverUrl }
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val warm = RadiolaColors.primary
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
        // Keep the viewport center on the world, even when the whole map fits.
        val limitX = unit * 180f
        val limitY = unit * 90f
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
    val status = when {
        loadFailed && !listMode -> stringResource(R.string.ui_map_unavailable)
        loading && updatedAt == 0L -> stringResource(R.string.ui_loading_receivers)
        directoryFailed && openWebRx && updatedAt == 0L -> stringResource(R.string.ui_directory_unavailable)
        directoryFailed && directoryReceivers.isEmpty() -> stringResource(R.string.ui_load_receivers_failed)
        directoryFailed -> stringResource(R.string.ui_update_failed_saved, directoryReceivers.size)
        else -> stringResource(R.string.ui_receiver_count, directoryReceivers.size)
    }
    MapFrame(
        modifier = modifier,
        source = source.storedValue,
        favoriteCount = groups.favorites.size,
        favoritesOnly = favoritesOnly,
        onToggleFavorites = { favoritesOnly = !favoritesOnly },
        status = status,
        warning = directoryFailed || (loadFailed && !listMode),
        loading = loading,
        listMode = listMode,
        onRefresh = { refresh++ },
        onToggleList = { listMode = !listMode },
    ) {
        if (!listMode) Canvas(Modifier.fillMaxSize().onSizeChanged { viewport = it }
            .panAndZoom { _, centroid, pan, scale -> transform(scale, pan, centroid) }
            .pointerInput(tapRadius, mapReceivers) { detectTapGestures(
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
            // Draw pinned markers last so adjacent ordinary markers cannot cover them.
            for (index in mapReceivers.indices.reversed()) {
                val receiver = mapReceivers[index]
                val position = point(receiver)
                if (position.x < -30.dp.toPx() || position.y < -30.dp.toPx() || position.x > size.width + 30.dp.toPx() || position.y > size.height + 30.dp.toPx()) continue
                val active = selectedReceiverUrl == receiver.url
                if (active) {
                    drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = .24f), Color.Transparent),
                        center = position, radius = 23.dp.toPx()), 23.dp.toPx(), position)
                    drawCircle(warm.copy(alpha = .7f), 10.dp.toPx(), position, style = Stroke(1.dp.toPx()))
                }
                if (index < groups.favorites.size) {
                    drawCircle(RadiolaColors.background, 8.dp.toPx(), position)
                    drawServerHeart(position, 13.dp.toPx(), warm, true)
                    continue
                }
                drawCircle(RadiolaColors.adaptive(Color(0xFFFCFDFF), Color(0xFF0C151B)), 6.dp.toPx(), position)
                drawCircle(if (active) RadiolaColors.adaptive(Color(0xFF0046CF), Color(0xFFFFD59A)) else warm.copy(alpha = .9f), 4.dp.toPx(), position)
                drawCircle(RadiolaColors.adaptive(Color(0xFFFCFDFF), Color(0xFF0C151B)), 1.5.dp.toPx(), position)

            }
        }
        if (favoritesOnly && mapReceivers.isEmpty() && !loading && !directoryFailed) {
            Text(stringResource(R.string.server_favorites_empty), color = RadiolaColors.text, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 52.dp)
                    .background(RadiolaColors.surface, RoundedCornerShape(6.dp)).padding(12.dp))
        } else if (listMode) WebSdrServerList(mapReceivers, selectedReceiverUrl,
            state = if (favoritesOnly) favoriteListState else allListState,
            favoriteUrls = favorites.urls,
            onToggleFavorite = ::toggleFavorite,
            onSelect = { selectReceiver(it); focusPending = true },
            modifier = Modifier.fillMaxSize().padding(top = MapBarHeight))
        if (!listMode && selectedReceiver != null) {
            val panel = remember { MutableTransitionState(false) }
            panel.targetState = showDetails
            AnimatedVisibility(
                visibleState = panel,
                modifier = Modifier.align(Alignment.TopStart).padding(top = MapBarHeight).padding(4.dp).clipToBounds(),
                enter = slideInHorizontally(tween(220)) { -it },
                exit = slideOutHorizontally(tween(180)) { -it },
            ) {
                key(selectedReceiver.url) {
                    ReceiverDetailsPanel(selectedReceiver, selectedReceiver.url in favorites.urls) {
                        toggleFavorite(selectedReceiver.url)
                    }
                }
            }
        }
        if (!listMode) {
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = MapBarHeight + 6.dp, end = 6.dp)
                    .clip(RoundedCornerShape(8.dp)).background(RadiolaColors.surface.copy(alpha = .92f)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MapAction(R.drawable.ic_map_zoom_in, R.string.map_zoom_in) { transform(1.5f) }
                MapAction(R.drawable.ic_map_zoom_out, R.string.map_zoom_out) { transform(1 / 1.5f) }
            }
        }
    }
}

@Composable
private fun MapAction(icon: Int, label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(painterResource(icon), stringResource(label), tint = RadiolaColors.primary)
    }
}

@Composable
private fun ReceiverDetailsPanel(receiver: WebSdrReceiver, favorite: Boolean, onToggleFavorite: () -> Unit) {
    val warm = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    val receiverName = mapPlainText(receiver.name)
    val location = mapPlainText(receiver.location)
    Column(
        Modifier.width(MapInfoCardWidth)
            .background(mapPanelColor)
            .padding(vertical = 6.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(receiverName, modifier = Modifier.weight(1f), color = warm, fontSize = 12.sp, lineHeight = 15.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                ServerHeart(favorite, Modifier.size(30.dp), onClick = onToggleFavorite)
            }
            val details = listOfNotNull(location.takeIf { it.isNotBlank() && !it.equals(receiverName, ignoreCase = true) },
                receiver.users?.let { stringResource(R.string.ui_listener_count, it) }).joinToString(" · ")
            if (details.isNotBlank()) Text(details, color = RadiolaColors.text, fontSize = 11.sp,
                lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(receiver.url, color = muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (receiver.bands.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp)
                .background(RadiolaColors.border.copy(alpha = .6f)))
            val mhz = stringResource(R.string.ui_mhz)
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(receiver.bands) { band ->
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(remember(band, mhz) {
                            String.format(Locale.US, "%.3f–%.3f %s", band.lowMHz, band.highMHz, mhz)
                        }, color = RadiolaColors.text, fontSize = 11.sp, lineHeight = 14.sp)
                        if (band.antenna.isNotBlank()) Text(mapPlainText(band.antenna),
                            color = muted, fontSize = 10.sp, lineHeight = 13.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun mapPlainText(value: String) = remember(value) {
    Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()
}

@Composable
private fun MapFrame(
    modifier: Modifier,
    source: String,
    favoriteCount: Int,
    favoritesOnly: Boolean,
    onToggleFavorites: () -> Unit,
    status: String,
    warning: Boolean,
    loading: Boolean,
    listMode: Boolean,
    onRefresh: () -> Unit,
    onToggleList: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    val accent = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    Box(modifier.clip(shape).border(1.dp, RadiolaColors.border, shape)) {
        val background = Brush.verticalGradient(listOf(
            RadiolaColors.adaptive(Color(0xFFEAF2FC), Color(0xFF111D24)),
            RadiolaColors.adaptive(Color(0xFFDFEBFA), Color(0xFF080F15)),
        ))
        Box(Modifier.fillMaxSize().clipToBounds().background(background), content = content)
        Row(
            Modifier.fillMaxWidth().height(MapBarHeight).background(RadiolaColors.surface)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(source, color = accent, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
            Box(Modifier.width(1.dp).height(12.dp).background(RadiolaColors.border))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(status, modifier = Modifier.weight(1f, fill = false), color = if (warning) RadiolaColors.warning else muted,
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ServerHeart(favoritesOnly, Modifier.height(22.dp).widthIn(min = 42.dp)
                    .background(if (favoritesOnly) RadiolaColors.primaryTint else Color.Transparent, RoundedCornerShape(4.dp)),
                    count = favoriteCount, onClick = onToggleFavorites)
            }
            val actionShape = RoundedCornerShape(4.dp)
            TextButton(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.height(20.dp),
                shape = actionShape,
                colors = ButtonDefaults.textButtonColors(
                    containerColor = accent, contentColor = RadiolaColors.onPrimary,
                    disabledContainerColor = RadiolaColors.primaryTint, disabledContentColor = muted,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_map_refresh), contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.ui_refresh), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            }
            TextButton(
                onClick = onToggleList,
                modifier = Modifier.height(20.dp),
                shape = actionShape,
                colors = ButtonDefaults.textButtonColors(containerColor = RadiolaColors.primaryTint, contentColor = accent),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(stringResource(if (listMode) R.string.ui_map else R.string.ui_list),
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            }
        }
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
