package com.example.sdr.ui.receiver

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.sdr.SpectrumFrame
import com.example.sdr.platform.SpectrumSmoothing
import com.example.sdr.receiver.LocalBand
import com.example.sdr.receiver.WaterfallHistory
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val LocalBand.stripColor: Color
    get() = when (this) {
        LocalBand.M80, LocalBand.M40, LocalBand.M20, LocalBand.M10,
        LocalBand.M2, LocalBand.CM70 -> Color(0xFF49D98B)
        LocalBand.FM -> Color(0xFF499BFF)
        LocalBand.AIR -> Color(0xFFFF953D)
        LocalBand.MARINE -> Color(0xFFBC89FF)
        LocalBand.CB, LocalBand.PMR -> Color(0xFFFFD34E)
        LocalBand.ISM -> Color(0xFF4CE3E9)
    }

private val edge get() = RadiolaColors.border
private val warm get() = RadiolaColors.primary
private val muted get() = RadiolaColors.secondaryText

@androidx.compose.runtime.Immutable
internal data class ReceiverPlotState(
    val centerHz: Double, val spanHz: Int, val bandwidthHz: Int,
    val channelOffsetHz: Long, val passbandOffsetHz: Long,
    val remote: Boolean,
    val showSpectrum: Boolean, val showWaterfall: Boolean,
    val receiving: Boolean,
    val spectrumSmoothing: SpectrumSmoothing,
    val automatic: Boolean,
    val interval: LongRange? = null,
    val waterfallPalette: com.example.sdr.platform.WaterfallTheme = com.example.sdr.platform.WaterfallTheme.CLASSIC,
)

internal data class ReceiverPlotNavigation(
    val onStep: (Long) -> Unit, val onZoomBy: (Float) -> Unit, val onContact: () -> Unit,
)

@Composable
internal fun ReceiverPlots(
    state: ReceiverPlotState,
    spectrum: State<SpectrumFrame?>,
    history: WaterfallHistory,
    automaticLevels: AutomaticDisplayLevels?,
    favorites: List<com.example.sdr.favorites.FavoriteStation>,
    onAutomatic: () -> Unit,
    onFavorite: (com.example.sdr.favorites.FavoriteStation) -> Unit,
    navigation: ReceiverPlotNavigation,
    rds: com.example.sdr.RdsInformation?,
    modifier: Modifier = Modifier,
) {
    // Observe frames only while plots are on screen.
    val levels = remember(automaticLevels) { mutableStateOf(automaticLevels?.levels) }
    if (automaticLevels != null) {
        val viewport by rememberUpdatedState(state)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(automaticLevels, spectrum, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                snapshotFlow { spectrum.value to viewport }.collect { (frame, plot) ->
                    if (frame == null) automaticLevels.reset()
                    else automaticLevels.update(frame, plot.centerHz, plot.spanHz,
                        android.os.SystemClock.elapsedRealtime(), plot.interval, plot.automatic)
                    levels.value = automaticLevels.levels
                }
            }
        }
    }
    Box(
        modifier
            .clipToBounds()
            .border(1.dp, edge, RoundedCornerShape(6.dp))
            .background(RadiolaColors.plot, RoundedCornerShape(6.dp))
    ) {
        Column(Modifier.fillMaxSize().padding(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 2.dp)) {
            ReceiverPlotHeader(
                stations = favorites,
                centerHz = state.centerHz,
                spanHz = state.spanHz,
                axisLabel = if (!state.showSpectrum) null else if (state.remote) {
                    if (automaticLevels != null) "dB" else stringResource(R.string.ui_relative)
                } else "dBFS",
                automatic = state.automatic,
                onAutomatic = onAutomatic,
                onFavorite = onFavorite,
            )
            val interval = state.interval
            val mask = if (interval == null) Modifier else Modifier.drawWithContent {
                drawContent()
                val inset = ReceiverPlotGeometry.frequencyInset.roundToPx().toFloat()
                val width = size.width - inset
                val low = state.centerHz - state.spanHz * .5
                val start = width * ((interval.first - low) / state.spanHz).toFloat().coerceIn(0f, 1f)
                val end = width * ((interval.last - low) / state.spanHz).toFloat().coerceIn(0f, 1f)
                if (start > 0) drawRect(RadiolaColors.plot, Offset(inset, 0f), Size(start, size.height))
                if (end < width) drawRect(RadiolaColors.plot, Offset(inset + end, 0f), Size(width - end, size.height))
            }
            Column(
                Modifier.fillMaxWidth().weight(1f).then(mask).plotNavigation(
                    state.spanHz, navigation.onStep, navigation.onZoomBy, navigation.onContact
                )
            ) {
                if (state.showSpectrum) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        AmberSpectrum(spectrum, state.spanHz, state.bandwidthHz, state.channelOffsetHz,
                            state.passbandOffsetHz.toInt(), state.centerHz, state.spectrumSmoothing,
                            Modifier.fillMaxSize(), relative = state.remote,
                            levels = levels)
                        FavoriteFrequencyGuides(favorites, state.centerHz, state.spanHz,
                            Modifier.fillMaxSize().padding(start = ReceiverPlotGeometry.frequencyInset))
                    }
                }
                if (state.showWaterfall) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        val draws = remember(history) { WaterfallDrawCounter() }
                        androidx.compose.runtime.key(history, state.remote) {
                            AndroidView(
                                factory = {
                                    WaterfallView(it, history,
                                        minimumRenderWidth = if (state.remote) history.binCount else 1024,
                                        draws = draws)
                                },
                                update = { view ->
                                    view.setPalette(state.waterfallPalette)
                                    view.setDisplayRange(levels.value?.waterfall, state.automatic)
                                    view.setTuning(state.centerHz.toLong(), state.spanHz)
                                },
                                modifier = Modifier.fillMaxSize().padding(start = ReceiverPlotGeometry.frequencyInset)
                            )
                        }
                        Canvas(Modifier.fillMaxSize().padding(start = ReceiverPlotGeometry.frequencyInset).clipToBounds()) {
                            val center = size.width * (0.5f + state.channelOffsetHz.toFloat() / state.spanHz)
                            val channelWidth = size.width * (state.bandwidthHz.toFloat() / state.spanHz)
                            val passbandCenter = size.width * (0.5f + (state.channelOffsetHz + state.passbandOffsetHz).toFloat() / state.spanHz)
                            val channelLeft = passbandCenter - channelWidth / 2f
                            val channelRight = passbandCenter + channelWidth / 2f
                            drawRect(
                                Brush.horizontalGradient(
                                    listOf(RadiolaColors.receiveChannel.copy(alpha = 20f / 255f), RadiolaColors.receiveChannel.copy(alpha = if (RadiolaColors.selected == RadiolaColors.Theme.LIGHT) .14f else 51f / 255f), RadiolaColors.receiveChannel.copy(alpha = 20f / 255f)),
                                    startX = channelLeft, endX = channelRight
                                ),
                                Offset(channelLeft, 0f), Size(channelWidth, size.height)
                            )
                            drawLine(RadiolaColors.receiveChannel.copy(alpha = if (state.passbandOffsetHz > 0) .08f else .22f), Offset(channelLeft, 0f), Offset(channelLeft, size.height), .65.dp.toPx())
                            drawLine(RadiolaColors.receiveChannel.copy(alpha = if (state.passbandOffsetHz < 0) .08f else .22f), Offset(channelRight, 0f), Offset(channelRight, size.height), .65.dp.toPx())
                            drawLine(RadiolaColors.receiveChannel.copy(alpha = 201f / 255f), Offset(center, 0f), Offset(center, size.height), 1.dp.toPx())
                        }
                        WaterfallBadges(if (state.receiving) draws else null, rds)
                    }
                }
            }
            if (state.showWaterfall && !state.remote) {
                Canvas(
                    Modifier.fillMaxWidth().padding(start = ReceiverPlotGeometry.frequencyInset)
                        .padding(vertical = 1.dp).height(1.dp)
                ) {
                    ReceiverPlotGeometry.forEachVisibleBand(state.centerHz, state.spanHz) { band, left, right ->
                        drawRect(band.stripColor, Offset(left * size.width, 0f),
                            Size((right - left) * size.width, size.height))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 14.dp)
                    .padding(start = ReceiverPlotGeometry.frequencyInset, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                for (fraction in listOf(-0.5, -0.25, 0.0, 0.25, 0.5)) {
                    val frequency = (state.centerHz + state.spanHz * fraction).roundToLong()
                    Text((if (state.spanHz < 10_000) "%.4f" else "%.3f").format(Locale.US, frequency / 1_000_000.0), color = muted, fontSize = 11.sp)
                }
            }
        }


    }
}

@Composable
private fun ReceiverPlotHeader(
    stations: List<com.example.sdr.favorites.FavoriteStation>,
    centerHz: Double,
    spanHz: Int,
    axisLabel: String?,
    automatic: Boolean,
    onAutomatic: () -> Unit,
    onFavorite: (com.example.sdr.favorites.FavoriteStation) -> Unit,
) {
    var controlsWidth by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth().height(ReceiverPlotGeometry.headerHeight)) {
        if (axisLabel != null) {
            Text(axisLabel, Modifier.align(Alignment.CenterStart).padding(start = 1.dp),
                color = muted, fontSize = ReceiverPlotGeometry.axisTextSize)
        }
        FavoriteFrequencyMarkers(stations, centerHz, spanHz,
            Modifier.fillMaxSize().padding(start = ReceiverPlotGeometry.frequencyInset),
            endInset = with(LocalDensity.current) { controlsWidth.toDp() } + 8.dp,
            onSelect = onFavorite)
        Row(
            Modifier.align(Alignment.CenterEnd).onSizeChanged { controlsWidth = it.width }.padding(end = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.ui_auto_short), color = if (automatic) warm else muted, fontSize = 10.sp,
                modifier = Modifier.clickable(onClick = onAutomatic)
                    .background(if (automatic) RadiolaColors.primaryTint else Color.Transparent, RoundedCornerShape(4.dp))
                    .border(.5.dp, if (automatic) warm else edge, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp))
            Text(stringResource(R.string.ui_span_khz, (spanHz / 1_000.0).roundToInt()), color = muted, fontSize = 11.sp)
        }
    }
}
