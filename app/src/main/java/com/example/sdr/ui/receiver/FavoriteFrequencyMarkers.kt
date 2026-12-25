package com.example.sdr.ui.receiver

import com.example.sdr.ui.components.RadiolaDropdownMenu
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.favorites.FavoriteStation
import com.example.sdr.ui.theme.RadiolaColors

private data class FavoriteLabelGroup(val stations: MutableList<FavoriteStation>, var left: Float, var width: Float)

private fun favoriteLabel(stations: List<FavoriteStation>): String =
    stations.first().name + if (stations.size > 1) " +${stations.size - 1}" else ""

/** Only the spectrum carries interactive labels; all RF anchors stay at their actual frequency. */
@Composable
internal fun FavoriteFrequencyMarkers(stations: List<FavoriteStation>, centerHz: Double, spanHz: Int,
    modifier: Modifier = Modifier, endInset: Dp = 0.dp, onSelect: (FavoriteStation) -> Unit) {
    val accent = RadiolaColors.primary
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = TextStyle(fontSize = 10.sp)
    BoxWithConstraints(modifier) {
        val low = centerHz - spanHz / 2.0
        val visible = remember(stations, centerHz, spanHz) {
            if (spanHz <= 0) emptyList() else stations.filter { it.frequencyHz.toDouble() in low..(low + spanHz) }.sortedBy { it.frequencyHz }
        }
        fun x(station: FavoriteStation) = ((station.frequencyHz - low) / spanHz * with(density) { maxWidth.toPx() }).toFloat()
        val groups = remember(visible, centerHz, spanHz, maxWidth, endInset, density) {
            val available = with(density) { (maxWidth - endInset).coerceAtLeast(1.dp).toPx() }
            val maxLabelWidth = with(density) { 104.dp.toPx() }.coerceAtMost(available)
            val padding = with(density) { 12.dp.toPx() }
            val gap = with(density) { 4.dp.toPx() }
            val result = mutableListOf<FavoriteLabelGroup>()
            fun labelWidth(title: String) =
                (measurer.measure(title, style, softWrap = false).size.width + padding).coerceAtMost(maxLabelWidth)
            visible.forEach { station ->
                val width = labelWidth(station.name)
                val left = (x(station) - width / 2).coerceIn(0f, (available - width).coerceAtLeast(0f))
                val previous = result.lastOrNull()
                if (previous != null && left < previous.left + previous.width + gap) {
                    previous.stations.add(station)
                    previous.width = labelWidth(favoriteLabel(previous.stations))
                    previous.left = previous.left.coerceAtMost(available - previous.width)
                    // A widened cluster can reach the preceding cluster near an edge.
                    while (result.size > 1) {
                        val before = result[result.lastIndex - 1]
                        if (previous.left >= before.left + before.width + gap) break
                        previous.stations.addAll(0, before.stations)
                        previous.width = labelWidth(favoriteLabel(previous.stations))
                        previous.left = before.left.coerceAtMost(available - previous.width)
                        result.removeAt(result.lastIndex - 1)
                    }
                } else result.add(FavoriteLabelGroup(mutableListOf(station), left, width))
            }
            result
        }
        groups.forEach { group ->
            key(group.stations.map { it.id }) {
                var expanded by remember { mutableStateOf(false) }
                val multiple = group.stations.size > 1
                val description = if (multiple) stringResource(R.string.ui_favorite_count, group.stations.size)
                    else stringResource(R.string.ui_tune_to, group.stations.first().name)
                val title = favoriteLabel(group.stations)
                Box(Modifier.align(Alignment.CenterStart).offset(x = with(density) { group.left.toDp() })
                    .width(with(density) { group.width.toDp() })) {
                    Text(title, color = accent, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                            .background(RadiolaColors.plot, RoundedCornerShape(4.dp))
                            .border(.65.dp, accent.copy(alpha = .7f), RoundedCornerShape(4.dp))
                            .semantics { contentDescription = description }
                            .clickable { if (multiple) expanded = true else onSelect(group.stations.first()) }
                            .padding(horizontal = 5.dp, vertical = 1.dp))
                    if (multiple) RadiolaDropdownMenu(expanded, onDismissRequest = { expanded = false }, containerColor = RadiolaColors.surface) {
                        group.stations.forEach { station ->
                            DropdownMenuItem(text = { Text("${station.name}  /  ${station.source.storedValue}", color = RadiolaColors.text) },
                                onClick = { expanded = false; onSelect(station) })
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun FavoriteFrequencyGuides(
    stations: List<FavoriteStation>,
    centerHz: Double,
    spanHz: Int,
    modifier: Modifier = Modifier,
) {
    val guide = RadiolaColors.adaptive(Color(0xFF167A78), Color(0xFF70C7C2))
    val frequencies = remember(stations) { stations.map { it.frequencyHz }.distinct() }
    Canvas(modifier) {
        if (spanHz <= 0) return@Canvas
        val low = centerHz - spanHz / 2.0
        clipRect {
            for (frequency in frequencies) {
                val fraction = (frequency - low) / spanHz
                if (fraction in 0.0..1.0) {
                    val x = (fraction * size.width).toFloat()
                    drawLine(guide.copy(alpha = .38f), Offset(x, 0f), Offset(x, size.height), .65.dp.toPx())
                }
            }
        }
    }
}
