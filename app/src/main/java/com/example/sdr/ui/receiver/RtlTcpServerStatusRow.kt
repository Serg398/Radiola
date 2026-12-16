package com.example.sdr.ui.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.sources.rtltcp.RtlTcpServerRuntime
import com.example.sdr.sources.rtltcp.UsbServerPhase
import com.example.sdr.ui.theme.RadiolaColors as C
import java.util.Locale

@Composable
internal fun RtlTcpServerStatusRow(server: RtlTcpServerRuntime, modifier: Modifier = Modifier) {
    val state = server.state
    val on = stringResource(R.string.ui_on).uppercase(Locale.ROOT)
    val off = stringResource(R.string.ui_off).uppercase(Locale.ROOT)
    fun toggleLabel(value: Boolean?) = if (value == null) "—" else if (value) on else off
    Row(modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ServerMetric("USB", server.deviceName ?: stringResource(R.string.ui_tcp_no_device), Modifier.weight(1.25f), monospace = false)
        ServerMetric(stringResource(R.string.ui_tcp_iq_speed),
            if (server.active) stringResource(R.string.ui_tcp_speed_value, state.bytesPerSecond / 1_000_000.0) else "—", Modifier.weight(1.15f))
        ServerMetric(stringResource(R.string.ui_tcp_iq_queue),
            if (state.sampleRate > 0) stringResource(R.string.ui_tcp_queue_value, state.queueMs) else "—", Modifier.weight(1f))
        ServerMetric(stringResource(R.string.ui_gain),
            if (state.rfAgc == true) stringResource(R.string.ui_auto_short)
            else state.gainTenthsDb?.let { stringResource(R.string.ui_tcp_gain_value, it / 10.0) } ?: "—", Modifier.weight(1f))
        ServerMetric("RF AGC", toggleLabel(state.rfAgc), Modifier.weight(.8f),
            color = if (state.rfAgc == true) C.primary else C.secondaryText, monospace = false)
        ServerMetric("BIAS-T", toggleLabel(state.biasT), Modifier.weight(.8f),
            color = if (state.biasT == true) C.primary else C.secondaryText, monospace = false)
    }
}

@Composable
private fun ServerMetric(label: String, value: String, modifier: Modifier,
    color: Color = C.text, monospace: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Text(label.uppercase(Locale.ROOT), color = C.secondaryText, fontSize = 8.sp, lineHeight = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RtlTcpServerAddress(server: RtlTcpServerRuntime, modifier: Modifier = Modifier) {
    val state = server.state
    val status = stringResource(when (state.phase) {
        UsbServerPhase.CONNECTED, UsbServerPhase.LISTENING ->
            if (state.addresses.isEmpty()) R.string.ui_tcp_no_wifi else R.string.ui_tcp_server_running
        UsbServerPhase.STARTING -> if (state.recovering) R.string.ui_reconnecting else R.string.ui_usb_server_starting
        UsbServerPhase.STOPPING -> R.string.ui_usb_server_stopping
        UsbServerPhase.PERMISSION -> R.string.ui_tcp_usb_permission
        UsbServerPhase.ERROR -> R.string.ui_tcp_server_error
        UsbServerPhase.OFF -> R.string.ui_usb_server_off
    })
    val statusColor = when (state.phase) {
        UsbServerPhase.CONNECTED, UsbServerPhase.LISTENING -> if (state.addresses.isNotEmpty()) C.success else C.secondaryText
        UsbServerPhase.ERROR -> C.primary
        else -> C.secondaryText
    }
    BoxWithConstraints(modifier) {
        val compact = maxWidth < 480.dp
        val small = maxWidth < 400.dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.width(if (compact) 112.dp else 144.dp).padding(start = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.ui_tcp_server_status).uppercase(Locale.ROOT),
                    color = C.secondaryText, fontSize = 8.sp, lineHeight = 10.sp, letterSpacing = .7.sp,
                    maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(5.dp).background(statusColor, CircleShape))
                    Text(status, color = statusColor, fontSize = 11.sp, lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.width(.65.dp).height(26.dp).background(C.border.copy(alpha = .65f)))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.addresses.firstOrNull() ?: "—", color = C.text, fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Light, fontSize = if (small) 20.sp else if (compact) 24.sp else 30.sp,
                        maxLines = 1, modifier = Modifier.alignByBaseline())
                    Text(":${server.port}",
                        color = C.secondaryText, fontFamily = FontFamily.Monospace,
                        fontSize = if (small) 15.sp else if (compact) 17.sp else 20.sp,
                        maxLines = 1, modifier = Modifier.alignByBaseline())
                }
            }
        }
    }
}
