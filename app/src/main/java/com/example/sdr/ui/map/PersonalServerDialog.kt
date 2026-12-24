package com.example.sdr.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.kiwi.kiwiAddress
import com.example.sdr.sources.serverKey
import com.example.sdr.sources.websdr.serverAddress
import com.example.sdr.ui.theme.RadiolaColors as C

@Composable
internal fun PersonalServerDialog(
    editing: InternetServer?,
    directory: List<InternetServer>,
    onClose: () -> Unit,
    onSave: (InternetServer) -> Unit,
) {
    var address by remember { mutableStateOf(editing?.url.orEmpty()) }
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    var protocol by remember { mutableStateOf(editing?.source) }
    var error by remember { mutableIntStateOf(0) }
    fun submit() {
        val url = if (protocol == ReceiverSource.KIWI_SDR) kiwiAddress(address) else serverAddress(address)
        if (url == null) {
            error = R.string.server_invalid
            return
        }
        val source = protocol ?: return
        val key = serverKey(source, url.toString())
        val existing = directory.firstOrNull { it.key == key }
        if (existing != null && existing.key != editing?.key) {
            error = R.string.server_duplicate
            return
        }
        val server = InternetServer(url.toString(), name.trim().ifBlank { url.host },
            "", Float.NaN, Float.NaN, null, emptyList(), source)
        onSave(server)
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(8.dp).widthIn(max = 476.dp).fillMaxWidth(),
            shape = RoundedCornerShape(10.dp), color = C.surface,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (editing == null) R.string.add_server_title else R.string.edit_server_title),
                        Modifier.weight(1f), color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    val close = stringResource(R.string.ui_close)
                    IconButton(onClick = onClose, modifier = Modifier.size(28.dp).semantics { contentDescription = close }) {
                        Text("×", color = C.secondaryText, fontSize = 21.sp, lineHeight = 22.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ServerField(
                        Modifier.weight(1.6f), stringResource(R.string.personal_address), "http://192.168.1.100:8073",
                        address, KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        invalid = error != 0,
                    ) {
                        address = it
                        error = 0
                    }
                    ServerField(
                        Modifier.weight(1f), stringResource(R.string.ui_name), stringResource(R.string.personal_optional),
                        name, KeyboardOptions(imeAction = ImeAction.Done),
                    ) { name = it.take(96) }
                }
                if (error != 0) Text(stringResource(error), color = C.warning, fontSize = 11.sp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    ProtocolSelector(protocol) {
                        protocol = it
                        error = 0
                    }
                    Button(
                        enabled = protocol != null && address.isNotBlank(), onClick = ::submit,
                        modifier = Modifier.height(32.dp).widthIn(min = 100.dp),
                        shape = RoundedCornerShape(5.dp), contentPadding = PaddingValues(horizontal = 14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = C.primary, contentColor = C.onPrimary,
                            disabledContainerColor = C.primaryTint, disabledContentColor = C.secondaryText),
                    ) {
                        Text(stringResource(if (editing == null) R.string.server_add else R.string.ui_save),
                            fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProtocolSelector(selected: ReceiverSource?, onSelect: (ReceiverSource) -> Unit) {
    Row(Modifier.selectableGroup().background(C.background, RoundedCornerShape(6.dp)).padding(2.dp)) {
        listOf(ReceiverSource.WEB_SDR, ReceiverSource.OPEN_WEB_RX, ReceiverSource.KIWI_SDR).forEach { option ->
            val active = option == selected
            Box(
                Modifier.size(84.dp, 28.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (active) C.primaryTint else Color.Transparent)
                    .selectable(active, role = Role.RadioButton) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(option.storedValue, fontSize = 12.sp, color = if (active) C.primary else C.secondaryText)
            }
        }
    }
}

@Composable
private fun ServerField(
    modifier: Modifier,
    label: String,
    placeholder: String,
    value: String,
    keyboard: KeyboardOptions,
    invalid: Boolean = false,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(5.dp)
    val border = when {
        invalid -> C.warning
        focused -> C.primary
        else -> C.border
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = C.secondaryText, fontSize = 11.sp, lineHeight = 14.sp)
        BasicTextField(
            value, onChange, singleLine = true, keyboardOptions = keyboard,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            textStyle = TextStyle(color = C.text, fontSize = 13.sp), cursorBrush = SolidColor(C.primary),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().height(34.dp).background(C.background, shape)
                    .border(1.dp, border, shape).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, fontSize = 12.sp, color = C.secondaryText.copy(alpha = .75f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            },
        )
    }
}
