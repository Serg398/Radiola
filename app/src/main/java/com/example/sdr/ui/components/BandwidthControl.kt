package com.example.sdr.ui.components

import com.example.sdr.ui.localization.optionLabel
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.DemodulationMode
import com.example.sdr.receiver.BandwidthOptions
import com.example.sdr.receiver.bandwidthLabel
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale

@Composable
fun BandwidthControl(mode: DemodulationMode, hz: Int, isDefault: Boolean, onChange: (Int?) -> Unit,
    options: BandwidthOptions = BandwidthOptions.forMode(mode), enabled: Boolean = true) {
    val warm = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    val surface = RadiolaColors.surface
    var expanded by remember(mode, enabled) { mutableStateOf(false) }
    var custom by remember(mode) { mutableStateOf(false) }
    var input by remember(mode) { mutableStateOf(TextFieldValue("")) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val menuAnchor = rememberCompactMenuAnchor()
    Box(menuAnchor.modifier) {
        Column(Modifier.width(68.dp).height(28.dp)
            .toolbarButtonSurface(menuOpen = expanded).clickable(enabled = enabled) { expanded = true },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(stringResource(R.string.ui_bw).uppercase(Locale.ROOT), Modifier.height(10.dp), color = muted, fontSize = 8.sp, style = ToolbarCaptionStyle)
            ToolbarValue(bandwidthLabel(hz), arrow = enabled)
        }
        DropdownMenu(offset = ToolbarMenuOffset, expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = menuAnchor.maxHeight), containerColor = surface) {
            Column(Modifier.width(164.dp)) {
                CompactMenuEntry(stringResource(R.string.ui_default_bandwidth, optionLabel(bandwidthLabel(options.defaultHz))), isDefault) {
                    expanded = false; onChange(null)
                }
                options.presets.forEach { value ->
                    CompactMenuEntry(bandwidthLabel(value), !isDefault && hz == value) {
                        expanded = false; onChange(value)
                    }
                }
                CompactMenuEntry(stringResource(R.string.ui_custom)) {
                    val text = (hz / 1000.0).toString()
                    input = TextFieldValue(text, selection = TextRange(0, text.length))
                    expanded = false; custom = true
                }
            }
        }
    }

    if (custom) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        val value = input.text.replace(',', '.').toDoubleOrNull()?.times(1000)
            ?.takeIf { it.isFinite() && it >= options.minimumHz && it <= options.maximumHz }?.toInt()
        AlertDialog(onDismissRequest = { custom = false }, containerColor = surface,
            title = { Text(stringResource(R.string.ui_mode_bandwidth, mode.label), color = warm) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${optionLabel(bandwidthLabel(options.minimumHz))} — ${optionLabel(bandwidthLabel(options.maximumHz))}", color = muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(input, { next ->
                            if (next.text.all { it.isDigit() || it == '.' || it == ',' } &&
                                next.text.count { it == '.' || it == ',' } <= 1) input = next
                        }, singleLine = true,
                            cursorBrush = SolidColor(warm),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                value?.let { onChange(it); keyboard?.hide(); custom = false }
                            }),
                            textStyle = TextStyle(color = warm, fontSize = 22.sp),
                            modifier = Modifier.weight(1f).focusRequester(focus).border(1.dp, muted, RoundedCornerShape(4.dp)).padding(10.dp))
                        Text(stringResource(R.string.ui_khz), Modifier.padding(start = 10.dp), color = muted)
                    }
                }
            },
            confirmButton = { TextButton(enabled = value != null, onClick = { value?.let(onChange); custom = false }) { Text(stringResource(R.string.ui_apply), color = if (value != null) warm else muted) } },
            dismissButton = { TextButton(onClick = { custom = false }) { Text(stringResource(R.string.ui_cancel), color = muted) } })
    }
}
