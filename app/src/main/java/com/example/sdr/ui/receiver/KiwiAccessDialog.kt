package com.example.sdr.ui.receiver

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.sdr.R
import com.example.sdr.sources.kiwi.KiwiServers
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun KiwiAccessDialog(servers: KiwiServers, entry: String, retry: Boolean = false,
    onDismiss: () -> Unit, onSave: () -> Unit) {
    val initial = remember(entry) { servers.access(entry) }
    var name by remember(entry) { mutableStateOf(initial.callsign) }
    var password by remember(entry) { mutableStateOf(if (retry) "" else initial.password) }
    val action = if (retry) R.string.ui_connect_full else R.string.ui_save
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(12.dp)
        Column(Modifier.width(380.dp).background(RadiolaColors.surface, shape)
            .border(.65.dp, RadiolaColors.border, shape).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(entry, color = RadiolaColors.text, fontSize = 15.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (retry) Text(stringResource(R.string.kiwi_password), color = RadiolaColors.warning, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                KiwiField(R.string.kiwi_callsign, name, KeyboardType.Text, Modifier.weight(1f)) { name = it }
                KiwiField(R.string.kiwi_pass, password, KeyboardType.Password, Modifier.weight(1f)) { password = it }
            }
            Text(stringResource(R.string.kiwi_optional), color = RadiolaColors.secondaryText, fontSize = 11.sp, lineHeight = 14.sp)
            if (password.isNotEmpty() && entry.startsWith("http:"))
                Text(stringResource(R.string.kiwi_http), color = RadiolaColors.warning, fontSize = 11.sp, lineHeight = 14.sp)
            Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.ui_cancel_short), color = RadiolaColors.secondaryText, fontSize = 12.sp)
                }
                TextButton(contentPadding = PaddingValues(horizontal = 10.dp), onClick = {
                    servers.setAccess(entry, name, password)
                    onSave()
                }) {
                    Text(stringResource(action), color = RadiolaColors.primary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun KiwiField(labelId: Int, value: String, type: KeyboardType, modifier: Modifier, onChange: (String) -> Unit) {
    val label = stringResource(labelId)
    val secret = type == KeyboardType.Password
    var focused by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, color = RadiolaColors.secondaryText, fontSize = 11.sp)
        BasicTextField(value, onChange, singleLine = true,
            textStyle = TextStyle(color = RadiolaColors.text, fontSize = 14.sp),
            cursorBrush = SolidColor(RadiolaColors.primary),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (secret) ImeAction.Done else ImeAction.Next),
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused }.padding(vertical = 6.dp))
        Box(Modifier.fillMaxWidth().height(.65.dp).background(if (focused) RadiolaColors.primary else RadiolaColors.border))
    }
}
