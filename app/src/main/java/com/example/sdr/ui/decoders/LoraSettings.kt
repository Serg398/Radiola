package com.example.sdr.ui.decoders

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.example.sdr.R
import com.example.sdr.decoders.LoraProfile
import com.example.sdr.receiver.bandwidthLabel

private val factors = listOf(0, 7, 8, 9, 10, 11, 12)
private val widths = listOf(0, 62500, 125000, 250000, 500000)
private const val Custom = -2
private val words = listOf(-1, 0x12, 0x34, Custom)

internal fun syncLabel(sync: Int) = "0x" + sync.toString(16).padStart(2, '0').uppercase()

@Composable
internal fun LoraSettings(profile: LoraProfile, change: (LoraProfile) -> Unit) {
    val auto = stringResource(R.string.ui_auto)
    var editing by remember { mutableStateOf(false) }
    SidebarMenu(profile.sf, factors,
        label = { if (it == 0) "SF · $auto" else "SF$it" },
        onSelect = { change(profile.copy(sf = it)) })
    SidebarMenu(profile.bandwidth, widths,
        label = { if (it == 0) "BW · $auto" else bandwidthLabel(it) },
        onSelect = { change(profile.copy(bandwidth = it)) })
    SidebarMenu(profile.sync, words,
        label = { when (it) {
            Custom -> stringResource(R.string.lora_custom)
            -1 -> "Sync · $auto"
            else -> "Sync · ${syncLabel(it)}"
        } },
        onSelect = { if (it == Custom) editing = true else change(profile.copy(sync = it)) })
    if (editing) {
        var input by remember { mutableStateOf(if (profile.sync < 0) "" else syncLabel(profile.sync).drop(2)) }
        AlertDialog(onDismissRequest = { editing = false },
            text = {
                OutlinedTextField(input, { value ->
                    val hex = value.trim().removePrefix("0x").removePrefix("0X")
                    if (hex.length <= 2 && hex.all { it.digitToIntOrNull(16) != null }) input = hex.uppercase()
                }, singleLine = true, prefix = { Text("0x") }, label = { Text(stringResource(R.string.lora_sync)) })
            },
            confirmButton = {
                TextButton(enabled = input.length == 2, onClick = {
                    change(profile.copy(sync = input.toInt(16)))
                    editing = false
                }) { Text(stringResource(R.string.lora_apply)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.lora_cancel)) } })
    }
}
