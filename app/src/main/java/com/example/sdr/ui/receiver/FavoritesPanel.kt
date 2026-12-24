package com.example.sdr.ui.receiver

import com.example.sdr.ui.localization.optionLabel
import com.example.sdr.ui.localization.receiverMessage
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.favorites.FavoriteStation
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.theme.RadiolaColors as C
import java.util.Locale

@Composable
internal fun FavoriteEditor(value: FavoriteStation, existing: Boolean, onSave: (FavoriteStation) -> Unit,
    onClose: () -> Unit) {
    val mhz = stringResource(R.string.ui_mhz)
    val defaultName = remember(value.frequencyHz, mhz) {
        val frequency = String.format(Locale.US, "%.6f", value.frequencyHz / 1e6)
        val whole = frequency.substringBefore('.')
        val fraction = frequency.substringAfter('.').trimEnd('0').padEnd(3, '0')
        "$whole.$fraction $mhz"
    }
    var name by remember(value.id) { mutableStateOf(if (existing && value.name != defaultName) value.name else "") }
    fun save() { onSave(value.copy(name = name.trim().ifBlank { defaultName })); onClose() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(260.dp).background(C.surface, RoundedCornerShape(12.dp))
            .border(.65.dp, C.border, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(defaultName, color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.ui_name), color = C.secondaryText, fontSize = 11.sp)
                BasicTextField(name, { name = it.take(100) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(vertical = 4.dp),
                    textStyle = TextStyle(color = C.text, fontSize = 16.sp),
                    cursorBrush = SolidColor(C.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    decorationBox = { input ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (name.isEmpty()) Text(defaultName, color = C.secondaryText.copy(alpha = .5f), fontSize = 16.sp)
                            input()
                        }
                    })
                Box(Modifier.fillMaxWidth().height(.65.dp).background(C.border))
            }
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = Modifier.height(34.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.ui_cancel), color = C.secondaryText, fontSize = 12.sp)
                }
                TextButton(onClick = { save() }, modifier = Modifier.height(34.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.ui_save), color = C.primary, fontSize = 12.sp)
                }
            }
        }
    }

}

private enum class FavoriteSort { NAME, FREQUENCY, MODE }

/** Shared by the header and every row so column edges cannot drift apart. */
private object FavoriteColumns {
    val frequency = 116.dp
    val modulation = 84.dp
    val bandwidth = 96.dp
    val source = 86.dp
    val actions = 32.dp
    val minimumWidth = frequency + modulation + bandwidth + source + actions + 220.dp
    const val nameWeight = .38f
    const val serverWeight = .62f
}

@Composable
internal fun FavoritesPanel(presentation: ReceiverPresentation, onEdit: (FavoriteStation) -> Unit, onClose: () -> Unit, usbConnected: Boolean,
    onActivate: () -> Unit = {}) {
    var filter by rememberSaveable { mutableStateOf<ReceiverSource?>(null) }
    var sort by rememberSaveable { mutableStateOf(FavoriteSort.NAME) }
    var descending by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<FavoriteStation?>(null) }
    BackHandler { presentation.cancelFavorite(); onClose() }
    val values = remember(presentation.favorites.stations, filter, sort, descending) {
        val comparator = when (sort) {
            FavoriteSort.NAME -> compareBy<FavoriteStation> { it.name.lowercase(Locale.ROOT) }
            FavoriteSort.FREQUENCY -> compareBy { it.frequencyHz }
            FavoriteSort.MODE -> compareBy { it.modeLabel.lowercase(Locale.ROOT) }
        }.thenBy { it.id }
        presentation.favorites.stations.filter { filter == null || it.source == filter }
            .sortedWith(if (descending) comparator.reversed() else comparator)
    }
    fun sortBy(column: FavoriteSort) {
        if (sort == column) descending = !descending else { sort = column; descending = false }
    }
    fun heading(label: String, column: FavoriteSort) = label + if (sort == column) {
        if (descending) " \u2193" else " \u2191"
    } else ""
    Column(
        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.ui_favorites),
                modifier = Modifier.weight(1f),
                color = C.text, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val sources = remember { listOf(null) + ReceiverSource.entries }
            sources.forEach { source ->
                val active = filter == source
                Text(
                    source?.storedValue ?: stringResource(R.string.ui_all),
                    modifier = Modifier.clickable { filter = source }
                        .padding(vertical = 4.dp)
                        .background(if (active) C.primaryTint else Color.Transparent, RoundedCornerShape(4.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    color = when {
                        active -> C.primary
                        source == ReceiverSource.USB && !usbConnected -> C.secondaryText.copy(alpha = .38f)
                        else -> C.secondaryText
                    },
                    fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1,
                )
            }
        }
        presentation.favoriteError?.let { Text(receiverMessage(it), color = C.warning, fontSize = 12.sp) }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            // Header and rows share one horizontal viewport on narrower screens.
            val tableWidth = maxOf(maxWidth, FavoriteColumns.minimumWidth)
            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                Column(Modifier.width(tableWidth).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        FavoriteCell(heading(stringResource(R.string.ui_name), FavoriteSort.NAME), Modifier.weight(FavoriteColumns.nameWeight).clickable { sortBy(FavoriteSort.NAME) }, header = true, active = sort == FavoriteSort.NAME)
                        FavoriteCell(heading(stringResource(R.string.ui_frequency), FavoriteSort.FREQUENCY), Modifier.width(FavoriteColumns.frequency).clickable { sortBy(FavoriteSort.FREQUENCY) }, header = true,
                            active = sort == FavoriteSort.FREQUENCY)
                        FavoriteCell(heading(stringResource(R.string.ui_modulation_column), FavoriteSort.MODE), Modifier.width(FavoriteColumns.modulation).clickable { sortBy(FavoriteSort.MODE) }, header = true, active = sort == FavoriteSort.MODE)
                        FavoriteCell(stringResource(R.string.ui_bw), Modifier.width(FavoriteColumns.bandwidth), header = true)
                        FavoriteCell(stringResource(R.string.ui_source), Modifier.width(FavoriteColumns.source), header = true)
                        FavoriteCell(stringResource(R.string.ui_server_band), Modifier.weight(FavoriteColumns.serverWeight), header = true)
                        Spacer(Modifier.width(FavoriteColumns.actions))
                    }
                    FavoriteDivider()
                    if (values.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.ui_favorites_empty), color = C.secondaryText, fontSize = 13.sp)
                    } else LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(values, key = { it.id }) { value ->
                            var menu by remember { mutableStateOf(false) }
                            val loading = presentation.applyingFavorite == value.id
                            val enabled = presentation.applyingFavorite == null
                            val actionDescription = stringResource(R.string.ui_actions_for, value.name)
                            Row(Modifier.fillMaxWidth().height(40.dp)
                                .background(if (loading) C.primary.copy(alpha = .07f) else Color.Transparent)
                                .clickable(enabled = enabled) { onActivate(); presentation.activateFavorite(value, onClose) },
                                verticalAlignment = Alignment.CenterVertically) {
                                FavoriteCell(value.name, Modifier.weight(FavoriteColumns.nameWeight), color = C.text)
                                FavoriteCell(String.format(Locale.US, "%.6f", value.frequencyHz / 1e6) + " " + stringResource(R.string.ui_mhz),
                                    Modifier.width(FavoriteColumns.frequency), color = C.primary, numeric = true)
                                FavoriteCell(value.modeLabel, Modifier.width(FavoriteColumns.modulation))
                                val bandwidth = value.bandwidthHz?.let { hz ->
                                    if (hz < 1000) "$hz Hz" else "${String.format(Locale.US, "%.3f", hz / 1000.0).trimEnd('0').trimEnd('.')} kHz"
                                } ?: stringResource(R.string.ui_default)
                                FavoriteCell(optionLabel(bandwidth), Modifier.width(FavoriteColumns.bandwidth))
                                FavoriteCell(value.source.storedValue, Modifier.width(FavoriteColumns.source),
                                    color = if (value.source == ReceiverSource.USB && !usbConnected) C.secondaryText.copy(alpha = .38f) else C.secondaryText)
                                FavoriteServerCell(value, Modifier.weight(FavoriteColumns.serverWeight))
                                Box(Modifier.width(FavoriteColumns.actions).fillMaxHeight()
                                    .background(if (menu) C.primaryTint else Color.Transparent, RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.Center) {
                                    if (loading) CircularProgressIndicator(Modifier.size(16.dp), color = C.primary, strokeWidth = 1.5.dp)
                                    else {
                                        Text("\u22ee", color = if (menu) C.primary else C.secondaryText, fontSize = 18.sp, lineHeight = 20.sp,
                                            modifier = Modifier.fillMaxSize().semantics { contentDescription = actionDescription }
                                                .clickable(enabled = enabled) { menu = true }.wrapContentSize())
                                        DropdownMenu(menu, onDismissRequest = { menu = false },
                                            modifier = Modifier.width(132.dp), containerColor = C.surface,
                                            shape = RoundedCornerShape(8.dp), tonalElevation = 0.dp, shadowElevation = 4.dp,
                                            border = BorderStroke(.5.dp, C.border.copy(alpha = .7f))) {
                                            FavoriteMenuAction(stringResource(R.string.ui_rename), C.text) { menu = false; onEdit(value) }
                                            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
                                                .height(.5.dp).background(C.border.copy(alpha = .5f)))
                                            FavoriteMenuAction(stringResource(R.string.ui_delete), C.warning) { menu = false; deleting = value }
                                        }
                                    }
                                }
                            }
                            FavoriteDivider()
                        }
                    }
                }
            }
        }
    }
    deleting?.let { value ->
        FavoriteDeleteConfirmation(value.name, onDismiss = { deleting = null },
            onDelete = { presentation.favorites.delete(value.id); deleting = null })
    }
}

@Composable
private fun FavoriteDeleteConfirmation(name: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(240.dp).background(C.surface, RoundedCornerShape(10.dp))
            .border(.5.dp, C.border.copy(alpha = .7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_delete_favorite), color = C.text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
            Text(name, color = C.secondaryText, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth().height(.5.dp).background(C.border.copy(alpha = .5f)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(30.dp).clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.ui_cancel), color = C.secondaryText, fontSize = 12.sp)
                }
                Box(Modifier.height(30.dp).background(C.warning.copy(alpha = .1f), RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, onClick = onDelete).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.ui_delete), color = C.warning, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun FavoriteMenuAction(label: String, color: Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(32.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
        Text(label, color = color, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
    }
}

@Composable
private fun FavoriteServerCell(station: FavoriteStation, modifier: Modifier) {
    val server = remember(station.serverName) {
        android.text.Html.fromHtml(station.serverName, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
    }
    val band = station.bandName
    if (server.isBlank() || band.isBlank() || server == band) {
        FavoriteCell(server.ifBlank { band.ifBlank { "—" } }, modifier)
        return
    }
    Column(modifier.padding(horizontal = 6.dp)) {
        Text(server, color = C.secondaryText, fontSize = 12.sp, lineHeight = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(band, color = C.secondaryText, fontSize = 10.sp, lineHeight = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FavoriteCell(text: String, modifier: Modifier, header: Boolean = false, active: Boolean = false,
    numeric: Boolean = false, color: Color = C.secondaryText) {
    Box(modifier.fillMaxHeight().padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart) {
        Text(text, color = if (header && active) C.primary else color, fontSize = if (header) 10.sp else 12.sp,
            fontWeight = if (header) FontWeight.Medium else FontWeight.Normal,
            style = TextStyle(fontFeatureSettings = if (numeric) "tnum" else null),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FavoriteDivider() {
    Box(Modifier.fillMaxWidth().height(.5.dp).background(C.border.copy(alpha = .6f)))
}
