package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.RadiolaApplication
import com.example.sdr.sources.rtltcp.UsbServerPhase
import com.example.sdr.ui.theme.RadiolaColors as C

@Composable
internal fun RtlTcpServerPanel(modifier: Modifier = Modifier) {
    val server = (LocalContext.current.applicationContext as RadiolaApplication).tcpServer
    val state = server.state
    val missingNetwork = state.addresses.isEmpty()
    val networkMessage = stringResource(R.string.ui_usb_server_network)
    Column(modifier.fillMaxSize().border(1.dp, C.border, RoundedCornerShape(6.dp))
        .background(C.surface, RoundedCornerShape(6.dp)).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.ui_usb_server), color = C.text, fontSize = 22.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally))
        if (missingNetwork) Text(networkMessage,
            color = C.secondaryText, fontSize = 12.sp)
        PhoneToClientDiagram(state.phase == UsbServerPhase.LISTENING || state.phase == UsbServerPhase.CONNECTED,
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 360.dp).fillMaxWidth().height(132.dp))
        HorizontalDivider(thickness = .65.dp, color = C.border.copy(alpha = .65f))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_tcp_clients), color = C.secondaryText, fontSize = 12.sp,
                fontWeight = FontWeight.Medium)
            if (state.client != null) Row(Modifier.fillMaxWidth().heightIn(min = 32.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(5.dp).background(C.success, RoundedCornerShape(50)))
                Text(state.client, color = C.text, fontSize = 14.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.ui_tcp_sent_volume, state.sentBytes / 1_000_000.0),
                    color = C.secondaryText, fontSize = 11.sp)
            } else Text(stringResource(R.string.ui_tcp_no_connections), color = C.secondaryText.copy(alpha = .65f),
                fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        }
        state.error?.takeUnless { missingNetwork && it == networkMessage }?.let { Text(it, color = C.primary, fontSize = 12.sp) }
        if (state.droppedBlocks > 0) Text(stringResource(R.string.ui_tcp_dropped_blocks, state.droppedBlocks),
            color = C.primary, fontSize = 12.sp)
    }
}
