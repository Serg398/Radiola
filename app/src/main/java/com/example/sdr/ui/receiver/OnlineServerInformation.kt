package com.example.sdr.ui.receiver

import com.example.sdr.ui.localization.receiverMessage
import com.example.sdr.ui.localization.optionLabel
import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.OnlineReceiverSession
import com.example.sdr.receiver.ReceiverConnectionState
import com.example.sdr.ui.theme.RadiolaColors

private val connectionStatusSize = TextAutoSize.StepBased(6.5.sp, 8.sp, .5.sp)

@Composable
internal fun OnlineServerInformation(sourceName: String, name: String, session: OnlineReceiverSession, startError: String?, listOnly: Boolean, paused: Boolean, modifier: Modifier = Modifier) {
    val reconnecting = session.reconnecting
    val failed = startError != null || session.state == ReceiverConnectionState.Error
    val status = when {
        failed -> "DISCONNECTED"
        reconnecting -> "RECONNECTING…"
        paused -> "PAUSED"
        session.state == ReceiverConnectionState.Connected -> "LIVE"
        session.state == ReceiverConnectionState.Connecting -> "CONNECTING…"
        else -> "OFFLINE"
    }
    val color = when {
        failed -> RadiolaColors.adaptive(Color(0xFFC63737), Color(0xFFEF6666))
        reconnecting -> RadiolaColors.warning
        session.state == ReceiverConnectionState.Connected -> RadiolaColors.primary
        else -> RadiolaColors.secondaryText
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ConnectionDot(color, reconnecting)
            Text("$sourceName / ${optionLabel(status)}", color = color, autoSize = connectionStatusSize, lineHeight = 10.sp,
                letterSpacing = .075.em, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Text(name.ifBlank { stringResource(if (listOnly) R.string.kiwi_select else R.string.ui_select_on_map) }, color = RadiolaColors.text,
            fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)))
        // Reconnect status already explains the temporary outage; keep the server name readable.
        val warning = startError ?: session.error ?: session.waterfallWarning
        if (warning != null && !reconnecting) Text(receiverMessage(warning), color = RadiolaColors.warning,
            fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ConnectionDot(color: Color, pulse: Boolean) {
    if (pulse) {
        val animation = rememberInfiniteTransition(label = "Server reconnect")
        val alpha = animation.animateFloat(.35f, 1f,
            infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "Connection dot opacity")
        Box(Modifier.size(4.dp).graphicsLayer { this.alpha = alpha.value }.background(color, CircleShape))
    } else {
        Box(Modifier.size(4.dp).background(color, CircleShape))
    }
}
