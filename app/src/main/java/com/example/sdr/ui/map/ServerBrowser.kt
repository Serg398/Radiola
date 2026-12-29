package com.example.sdr.ui.map

import android.graphics.Paint
import android.graphics.RectF
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sdr.R
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.CatalogRefresh
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.ServerCatalog
import com.example.sdr.sources.mergeServers
import com.example.sdr.sources.serverKey
import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.ui.panAndZoom
import com.example.sdr.ui.theme.LocalSystemDensity
import com.example.sdr.ui.theme.RadiolaColors
import kotlin.math.log2
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ReceiverFocusZoom = 8f

/** Offline map rendered by the app from public-domain Natural Earth geometry. */
@Composable
internal fun ServerBrowser(
    directories: ServerCatalog,
    receiving: Boolean,
    modifier: Modifier = Modifier,
    selectedReceiverUrl: String? = null,
    source: ReceiverSource = ReceiverSource.WEB_SDR,
    onReceiverSelected: (InternetServer) -> Unit = {},
    onServerRemoved: (InternetServer) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(directories) { directories.load() }
    val stores = directories.saved ?: return
    val webStars = stores.webStars
    val rxStars = stores.rxStars
    val kiwiStars = stores.kiwiStars
    val personal = stores.personal
    val remote = stores.imported.online
    var filter by rememberSaveable { mutableStateOf(ServerFilter.ALL) }
    val favoritesOnly = filter == ServerFilter.FAVORITES
    val personalListState = rememberLazyListState()
    val allListState = rememberLazyListState()
    fun toggleFavorite(receiver: InternetServer) {
        // Keep the pinned group visible at the top, but preserve the anchor further down.
        if (allListState.firstVisibleItemIndex == 0) allListState.requestScrollToItem(0)
        stores.stars(receiver).toggle(receiver.url)
    }
    val favoriteListState = rememberLazyListState()
    var listMode by rememberSaveable { mutableStateOf(remote.isEmpty()) }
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

    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<InternetServer?>(null) }
    val visiblePersonal = remember(stores.imported, personal.entries) {
        stores.imported.visiblePersonal(personal.entries)
    }
    val catalog = remember(remote, visiblePersonal) {
        mergeServers(remote, visiblePersonal)
    }
    val personalKeys = remember(visiblePersonal) { visiblePersonal.mapTo(hashSetOf()) { it.key } }
    val personalOnly = filter == ServerFilter.PERSONAL && personalKeys.isNotEmpty()
    LaunchedEffect(personalKeys.isEmpty()) {
        if (personalKeys.isEmpty() && filter == ServerFilter.PERSONAL) filter = ServerFilter.ALL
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
    var focusPending by rememberSaveable { mutableStateOf(false) }
    val currentSelectionCallback by rememberUpdatedState(onReceiverSelected)
    fun selectReceiver(receiver: InternetServer?) {
        showDetails = receiver != null
        receiver?.let(currentSelectionCallback)
    }
    val favoriteKeys = remember(webStars.urls, rxStars.urls, kiwiStars.urls) {
        buildSet {
            webStars.urls.forEach { add(serverKey(ReceiverSource.WEB_SDR, it)) }
            kiwiStars.urls.forEach { add(serverKey(ReceiverSource.KIWI_SDR, it)) }
            rxStars.urls.forEach { add(serverKey(ReceiverSource.OPEN_WEB_RX, it)) }
        }
    }
    val groups = remember(catalog, favoriteKeys) { ServerGroups(catalog, favoriteKeys) }
    val ownServers = remember(groups, personalKeys) {
        if (personalKeys.isEmpty()) emptyList() else groups.ordered.filter { it.key in personalKeys }
    }
    val catalogFilters = remember(groups, ownServers) { serverFilters(groups, ownServers) }
    val mapReceivers = catalogFilters.getValue(filter)
    val siteIndex by produceState<Map<ServerFilter, List<List<InternetServer>>>>(emptyMap(), catalogFilters) {
        value = withContext(Dispatchers.Default) { catalogFilters.mapValues { serverSites(it.value) } }
    }
    val sites = siteIndex[filter].orEmpty()
    var choices by remember(mapReceivers) { mutableStateOf<List<InternetServer>?>(null) }
    val selectedReceiver = remember(mapReceivers, source, selectedReceiverUrl) {
        selectedReceiverUrl?.let { url ->
            val key = serverKey(source, url)
            mapReceivers.firstOrNull { it.key == key }
        }
    }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val warm = RadiolaColors.primary
    val density = LocalDensity.current
    val markerBorder = RadiolaColors.adaptive(Color(0xFFFCFDFF), Color(0xFF0C151B))
    val selectedColor = RadiolaColors.adaptive(Color(0xFF0046CF), Color(0xFFFFD59A))
    val markers = remember(density, markerBorder, warm, selectedColor) {
        ServerMarkers(density, markerBorder, warm.copy(alpha = .9f), selectedColor)
    }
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
    fun nearestSite(tap: Offset): List<InternetServer>? {
        val unit = min(viewport.width / 360f, viewport.height / 180f) * zoom
        val x = viewport.width / 2f + panX - tap.x
        val y = viewport.height / 2f + panY - tap.y
        var best = tapRadius * tapRadius
        var nearest: List<InternetServer>? = null
        for (site in sites) {
            val receiver = site.first()
            val dx = x + receiver.lon * unit
            val dy = y - receiver.lat * unit
            val distance = dx * dx + dy * dy
            if (distance < best) {
                best = distance
                nearest = site
            }
        }
        return nearest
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
        if (!site.located || !focusPending || listMode || viewport.width == 0 || viewport.height == 0) return@LaunchedEffect
        val unit = min(viewport.width / 360f, viewport.height / 180f) * ReceiverFocusZoom
        val scale = ReceiverFocusZoom / zoom
        transform(scale, Offset(-site.lon * unit - panX * scale, site.lat * unit - panY * scale))
    }
    var revealKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revealKey, mapReceivers) {
        val key = revealKey ?: return@LaunchedEffect
        val index = mapReceivers.indexOfFirst { it.key == key }
        if (index >= 0) allListState.scrollToItem(index)
        revealKey = null
    }
    fun removeServer(server: InternetServer) {
        stores.remove(server)
        onServerRemoved(server)
    }
    if (adding || editing != null) PersonalServerDialog(editing, catalog, onClose = {
        adding = false
        editing = null
    }) { receiver ->
        val previous = editing
        editing = null
        adding = false
        stores.save(previous, receiver)
        if (previous == null) {
            filter = ServerFilter.ALL
            listMode = true
            if (!receiving) selectReceiver(receiver)
            revealKey = receiver.key
            focusPending = receiver.located
        } else {
            if (previous.source == source && previous.url == selectedReceiverUrl) selectReceiver(receiver)
        }
    }
    choices?.let { servers ->
        Dialog(onDismissRequest = { choices = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ServerList(servers, selectedReceiver?.key, rememberLazyListState(), favoriteKeys,
                personalKeys = emptySet(), onEdit = {}, onRemove = {},
                onToggleFavorite = { choices = null; toggleFavorite(it) },
                onSelect = { choices = null; selectReceiver(it) },
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(.92f).heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(10.dp)).background(RadiolaColors.surface).padding(6.dp))
        }
    }
    MapFrame(
        modifier = modifier,
        filter = filter,
        filters = catalogFilters,
        showMapToggle = remote.isNotEmpty(),
        onAdd = { adding = true },
        refreshing = directories.refreshing,
        onRefresh = {
            scope.launch {
                val message = when (directories.load(force = true)) {
                    CatalogRefresh.UPDATED -> R.string.catalog_updated
                    CatalogRefresh.UNCHANGED -> R.string.catalog_unchanged
                    CatalogRefresh.FAILED -> R.string.catalog_refresh_failed
                    CatalogRefresh.SKIPPED -> return@launch
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        },
        onFilter = { next ->
            if (filter != next) {
                if (next.source != null || filter.source != null) {
                    allListState.requestScrollToItem(0)
                }
                filter = next
            }
        },
        favoriteCount = groups.favorites.size,
        personalCount = personalKeys.size,
        listMode = listMode,
        onToggleList = { listMode = !listMode },
    ) {
        if (!listMode) Canvas(Modifier.fillMaxSize().onSizeChanged { viewport = it }
            .panAndZoom { _, centroid, pan, scale -> transform(scale, pan, centroid) }
            .pointerInput(tapRadius, sites) { detectTapGestures(
                onDoubleTap = { transform(1.8f, anchor = it) },
                onTap = { tap ->
                    val site = nearestSite(tap)
                    if (site != null && site.size > 1) choices = site
                    else selectReceiver(site?.first())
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
            val landEdge = RadiolaColors.adaptive(Color(0xFFE0EAF6), Color(0xFF16232A))
            val landFill = RadiolaColors.adaptive(Color(0xFFD2E1F2), Color(0xFF26353A))
            val coastline = RadiolaColors.adaptive(Color(0xFFACBED5), Color(0xFF61706D)).copy(alpha = .65f)
            val borderColor = RadiolaColors.adaptive(Color(0xFF8CA9CE), Color(0xFFAB9C80)).copy(alpha = .55f)
            withTransform({ translate(center.x, center.y); scale(unit, unit, pivot = Offset.Zero) }) {
                val visible = androidx.compose.ui.geometry.Rect(
                    -center.x / unit, -center.y / unit,
                    (size.width - center.x) / unit, (size.height - center.y) / unit)
                    .inflate(4.dp.toPx() / unit)
                val coast = Stroke(4.dp.toPx() / unit)
                val outline = Stroke(.6.dp.toPx() / unit)
                val boundary = Stroke(.65.dp.toPx() / unit)
                land.forEachIndexed { index, path ->
                    if (!landBounds[index].overlaps(visible)) return@forEachIndexed
                    drawPath(path, landEdge, style = coast)
                    drawPath(path, landFill)
                    drawPath(path, coastline, style = outline)
                }
                borders.forEachIndexed { index, path ->
                    if (!borderBounds[index].overlaps(visible)) return@forEachIndexed
                    drawPath(path, borderColor,
                        style = boundary)
                }
            }
            cityPaint.textSize = labelSize
            cityOutline.color = RadiolaColors.background.toArgb()
            cityPaint.color = RadiolaColors.text.toArgb()
            cityOutline.textSize = labelSize
            cityOutline.strokeWidth = 3.dp.toPx()
            val ascent = cityPaint.ascent()
            val cityColor = RadiolaColors.adaptive(Color(0xFF536E91), Color(0xFFADB5B1))
            val radius = 1.5.dp.toPx()
            labels.forEach { label ->
                val city = label.city
                val x = center.x + city.lon * unit
                val y = center.y - city.lat * unit
                val left = x + labelGap
                val top = y - labelSize / 2
                val textWidth = label.width
                // Cull only when both the point and its entire label are offscreen.
                // Visibility never depends on other labels, markers or map panels.
                if (maxOf(x + radius, left + textWidth + cityOutline.strokeWidth) < 0f ||
                    minOf(x - radius, left - cityOutline.strokeWidth) > size.width ||
                    maxOf(y + radius, top + labelSize + cityOutline.strokeWidth) < 0f ||
                    minOf(y - radius, top - cityOutline.strokeWidth) > size.height) return@forEach
                drawCircle(cityColor, radius, Offset(x, y))
                val baseline = top - ascent
                drawContext.canvas.nativeCanvas.drawText(city.name, left, baseline, cityOutline)
                drawContext.canvas.nativeCanvas.drawText(city.name, left, baseline, cityPaint)
            }
            val margin = 30.dp.toPx()
            // Draw pinned markers last so adjacent ordinary markers cannot cover them.
            for (index in sites.indices.reversed()) {
                val site = sites[index]
                val first = site.first()
                val active = selectedReceiver != null && selectedReceiver.lon == first.lon && selectedReceiver.lat == first.lat
                val receiver = if (active) requireNotNull(selectedReceiver) else first
                val position = Offset(center.x + receiver.lon * unit, center.y - receiver.lat * unit)
                if (position.x < -margin || position.y < -margin || position.x > size.width + margin || position.y > size.height + margin) continue
                if (active) {
                    drawCircle(Brush.radialGradient(listOf(warm.copy(alpha = .24f), Color.Transparent),
                        center = position, radius = 23.dp.toPx()), 23.dp.toPx(), position)
                    drawCircle(warm.copy(alpha = .7f), 10.dp.toPx(), position, style = Stroke(1.dp.toPx()))
                }
                if (first.key in favoriteKeys) {
                    drawCircle(RadiolaColors.background, 8.dp.toPx(), position)
                    drawServerHeart(position, 13.dp.toPx(), warm, true)
                    continue
                }
                markers.draw(drawContext.canvas.nativeCanvas, receiver.source, active, position)
            }
        }
        if (loadFailed && !listMode) {
            Text(stringResource(R.string.ui_map_unavailable), Modifier.align(Alignment.Center), color = RadiolaColors.warning)
        }
        if (!listMode && !loadFailed && mapReceivers.isNotEmpty() && siteIndex[filter]?.isEmpty() == true) {
            Text(stringResource(R.string.servers_without_coordinates), color = RadiolaColors.text, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp)
                    .background(RadiolaColors.surface, RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
        if (favoritesOnly && mapReceivers.isEmpty()) {
            Text(stringResource(R.string.server_favorites_empty), color = RadiolaColors.text, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 52.dp)
                    .background(RadiolaColors.surface, RoundedCornerShape(6.dp)).padding(12.dp))
        } else if (listMode) ServerList(mapReceivers, selectedReceiver?.key,
            state = when {
                personalOnly -> personalListState
                favoritesOnly -> favoriteListState
                else -> allListState
            },
            favoriteKeys = favoriteKeys,
            personalKeys = personalKeys,
            onEdit = { server -> editing = personal.entries.firstOrNull { it.key == server.key } },
            onRemove = ::removeServer,
            onToggleFavorite = ::toggleFavorite,
            onSelect = { selectReceiver(it); focusPending = it.located },
            modifier = Modifier.fillMaxSize().padding(top = MapBarHeight))
        if (!listMode && selectedReceiver?.located == true) {
            val panel = remember { MutableTransitionState(false) }
            panel.targetState = showDetails
            AnimatedVisibility(
                visibleState = panel,
                modifier = Modifier.align(Alignment.TopStart).padding(top = MapBarHeight).padding(4.dp).clipToBounds(),
                enter = slideInHorizontally(tween(220)) { -it },
                exit = slideOutHorizontally(tween(180)) { -it },
            ) {
                key(selectedReceiver.key) {
                    ReceiverDetailsPanel(selectedReceiver, selectedReceiver.key in favoriteKeys) {
                        toggleFavorite(selectedReceiver)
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
