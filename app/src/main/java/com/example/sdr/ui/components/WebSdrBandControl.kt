package com.example.sdr.ui.components

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import com.example.sdr.receiver.LocalBand
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.ReceiverBand
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale

internal fun kiwiBandRange(band: ReceiverBand, fullBand: ReceiverBand? = null): String {
    // Inclusive mask edges are one Hz inside the nominal limits.
    fun edge(hz: Long): String = when (hz % 1000) {
        0L, 1L, 999L -> ((hz + 500) / 1000).toString()
        else -> (hz / 1000.0).toString()
    }
    fun range(value: ReceiverBand) = "${edge(value.lowHz)}-${edge(value.highHz)}"
    return if (fullBand == null) range(band) else "${range(fullBand)} (${range(band)})"
}

@Composable
internal fun WebSdrBandControl(
    bands: List<ReceiverBand>, selected: Int, active: Boolean, kiwi: Boolean = false,
    fullBand: ReceiverBand? = null, onSelect: (Int) -> Unit,
) {
    var expanded by remember(bands, active) { mutableStateOf(false) }
    val columns = if (kiwi && bands.size > 5) 2 else 1
    val width = if (columns == 2) 336.dp else 218.dp
    BandMenu(bands.getOrNull(selected)?.name.orEmpty(), active && bands.isNotEmpty(), expanded, { expanded = it }, width) {
        for (first in bands.indices step columns) {
            Row(Modifier.fillMaxWidth()) {
                repeat(columns) { column ->
                    val index = first + column
                    Column(Modifier.weight(1f)) {
                        val band = bands.getOrNull(index) ?: return@Column
                        CompactMenuEntry(band.name.ifBlank { stringResource(R.string.ui_band_number, index + 1) },
                            index == selected,
                            subtitle = when {
                                band.spanHz <= 0 -> stringResource(R.string.ui_select_range)
                                kiwi -> kiwiBandRange(band, fullBand)
                                else -> String.format(Locale.US, "%.3f – %.3f MHz", band.lowHz / 1e6, band.highHz / 1e6)
                            }) {
                            expanded = false
                            onSelect(index)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalBand.label() = when (this) {
    LocalBand.AIR -> stringResource(R.string.band_air)
    LocalBand.MARINE -> stringResource(R.string.band_marine)
    LocalBand.CM70 -> stringResource(R.string.band_70cm)
    LocalBand.M80, LocalBand.M40, LocalBand.M20, LocalBand.M10, LocalBand.M2 ->
        stringResource(R.string.band_meters, name.drop(1))
    LocalBand.CB, LocalBand.FM, LocalBand.PMR, LocalBand.ISM -> name
}

@Composable
internal fun LocalBandControl(hz: Long, onSelect: (LocalBand) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = LocalBand.at(hz)
    BandMenu(current?.label().orEmpty(), true, expanded, { expanded = it }, 228.dp) {
        Column(Modifier.selectableGroup().padding(horizontal = 6.dp)) {
            for (row in LocalBand.entries.chunked(3)) {
                Row(Modifier.fillMaxWidth()) {
                    for (band in row) {
                        val active = band == current
                        Box(Modifier.weight(1f).height(32.dp).padding(1.dp)
                            .background(if (active) RadiolaColors.activeMode else Color.Transparent, RoundedCornerShape(4.dp))
                            .selectable(selected = active, role = Role.RadioButton) {
                                expanded = false
                                onSelect(band)
                            }, contentAlignment = Alignment.Center) {
                            Text(band.label(), fontSize = 11.sp, maxLines = 1,
                                color = if (active) RadiolaColors.onActiveMode else RadiolaColors.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BandMenu(label: String, enabled: Boolean, expanded: Boolean, onExpanded: (Boolean) -> Unit,
    width: Dp, content: @Composable ColumnScope.() -> Unit) {
    val menuAnchor = rememberCompactMenuAnchor()
    Box(menuAnchor.modifier) {
        Column(
            Modifier.height(28.dp).widthIn(min = 64.dp, max = 120.dp)
                .toolbarButtonSurface(menuOpen = expanded)
                .clickable(enabled = enabled) { onExpanded(true) }
                .padding(horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.ui_band), Modifier.height(10.dp), color = RadiolaColors.secondaryText, fontSize = 8.sp, style = ToolbarCaptionStyle)
            ToolbarValue(label.ifBlank { "—" },
                color = if (enabled) RadiolaColors.primary else RadiolaColors.text.copy(alpha = 0.5f))
        }
        DropdownMenu(offset = ToolbarMenuOffset, expanded = expanded, onDismissRequest = { onExpanded(false) },
            modifier = Modifier.width(width).heightIn(max = menuAnchor.maxHeight),
            containerColor = RadiolaColors.surface, content = content)
    }
}
