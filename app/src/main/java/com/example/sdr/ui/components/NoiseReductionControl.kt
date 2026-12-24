package com.example.sdr.ui.components

import com.example.sdr.ui.localization.optionLabel
import com.example.sdr.DemodulationMode
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.audio.HamNoiseSettings
import com.example.sdr.audio.NoiseReductionLevel
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun NoiseReductionControl(mode: DemodulationMode) {
    if (HamNoiseSettings.model(mode) == 0) return
    var expanded by remember { mutableStateOf(false) }
    val selected = HamNoiseSettings.level
    val active = selected != NoiseReductionLevel.OFF
    val description = stringResource(R.string.ui_nr_access, stringResource(if (active) R.string.ui_on else R.string.ui_off_access))
    val menuAnchor = rememberCompactMenuAnchor()
    Box(menuAnchor.modifier) {
        Column(Modifier.width(48.dp).height(28.dp).toolbarButtonSurface(active = active, menuOpen = expanded)
            .clickable { expanded = true }
            .semantics { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("NR", Modifier.height(10.dp), color = if (active) RadiolaColors.primary else RadiolaColors.secondaryText,
                fontSize = 8.sp, style = ToolbarCaptionStyle)
            Text(if (active) optionLabel(selected.name) else stringResource(R.string.ui_off), Modifier.height(13.dp),
                color = if (active) RadiolaColors.primary else RadiolaColors.secondaryText, fontSize = 11.sp, style = ToolbarValueStyle)
        }
        DropdownMenu(offset = ToolbarMenuOffset, expanded = expanded, onDismissRequest = { expanded = false; HamNoiseSettings.save() },
            modifier = Modifier.width(120.dp).heightIn(max = menuAnchor.maxHeight), containerColor = RadiolaColors.surface) {
            Text(if (mode == DemodulationMode.CW) stringResource(R.string.ui_nr_cw) else stringResource(R.string.ui_nr_voice), color = RadiolaColors.secondaryText, fontSize = 10.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            NoiseReductionLevel.entries.forEach { level ->
                CompactMenuEntry(level.name, selected == level) {
                    HamNoiseSettings.selectLevel(level); expanded = false
                }
            }
        }
    }
}
