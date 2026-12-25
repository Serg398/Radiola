package com.example.sdr.ui.components

import com.example.sdr.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.ui.theme.RadiolaColors

private val buttonTextSize = TextAutoSize.StepBased(
    minFontSize = 8.sp, maxFontSize = 10.sp, stepSize = 0.5.sp,
)

@Composable
internal fun AdaptiveButtonLabel(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontWeight = FontWeight.Medium,
        lineHeight = 12.sp,
        autoSize = buttonTextSize,
        maxLines = 1,
        softWrap = false,
    )
}

internal enum class PlaybackAction(val label: Int) {
    CONNECT(R.string.ui_connect),
    DISCONNECT(R.string.ui_disconnect),
    START(R.string.ui_start),
    STOP(R.string.ui_stop),
    CANCEL(R.string.ui_cancel_short),
    STOPPING(R.string.ui_stopping),
    ACCESS(R.string.ui_access),
    PAUSED(R.string.receiver_paused),
}

@Composable
internal fun SourcePlaybackControl(
    source: ReceiverSource,
    onSourceChange: (ReceiverSource) -> Unit,
    onInternetSelect: () -> Unit,
    connected: Boolean,
    action: PlaybackAction,
    enabled: Boolean,
    onAction: () -> Unit,
    serverSelected: Boolean = false,
    onServerSelect: () -> Unit = {},
) {
    val rtlSdrLabel = "RTL-SDR"
    val internetLabel = stringResource(R.string.internet_sdr)
    val selectedLabel = when {
        source.online -> internetLabel
        source == ReceiverSource.USB -> rtlSdrLabel
        else -> source.storedValue
    }
    val clientLabel = stringResource(R.string.ui_rtl_tcp_client)
    val serverLabel = stringResource(R.string.ui_rtl_tcp_server_source)
    val sourceDescription = stringResource(R.string.ui_choose_source,
        if (serverSelected) serverLabel else if (source == ReceiverSource.RTL_TCP) clientLabel else selectedLabel)
    val actionLabel = stringResource(action.label).uppercase(java.util.Locale.ROOT)
    val actionDescription = when (action) {
        PlaybackAction.ACCESS -> stringResource(R.string.ui_usb_access)
        PlaybackAction.PAUSED -> stringResource(R.string.receiver_resume)
        else -> actionLabel
    }
    val shape = RoundedCornerShape(4.dp)
    val warm = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.width(148.dp).height(28.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                Modifier.width(if (source.online && !serverSelected) 86.dp else 72.dp).fillMaxHeight()
                    .border(.65.dp, RadiolaColors.border.copy(alpha = .65f), shape).clip(shape).background(RadiolaColors.surface)
                    .semantics { contentDescription = sourceDescription }
                    .clickable { expanded = !expanded }.padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(5.dp).background(
                    if (connected) RadiolaColors.success else muted, RoundedCornerShape(3.dp),
                ))
                if (serverSelected || source == ReceiverSource.RTL_TCP) {
                    Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                        AdaptiveButtonLabel("RTL-TCP", RadiolaColors.text)
                        Text(stringResource(if (serverSelected) R.string.ui_tcp_server_role else R.string.ui_tcp_client_role).uppercase(java.util.Locale.ROOT),
                            color = muted, fontSize = 7.sp, lineHeight = 8.sp, maxLines = 1)
                    }
                } else {
                    AdaptiveButtonLabel(selectedLabel, RadiolaColors.text, Modifier.weight(1f, fill = false))
                }
                Text(if (expanded) "▴" else "▾", color = warm, fontSize = 11.sp)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                offset = ToolbarMenuOffset,
                modifier = Modifier.width(124.dp),
                containerColor = RadiolaColors.surface,
                shape = RoundedCornerShape(6.dp),
            ) {
                fun select(option: ReceiverSource) {
                    expanded = false
                    onSourceChange(option)
                }
                val selected = source.takeUnless { serverSelected }
                CompactMenuEntry(rtlSdrLabel, selected == ReceiverSource.USB) { select(ReceiverSource.USB) }
                CompactMenuEntry(internetLabel, selected?.online == true) {
                    expanded = false
                    onInternetSelect()
                }
                HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 3.dp), color = RadiolaColors.border)
                CompactMenuEntry(clientLabel, selected == ReceiverSource.RTL_TCP) { select(ReceiverSource.RTL_TCP) }
                CompactMenuEntry(serverLabel, serverSelected) {
                    expanded = false
                    onServerSelect()
                }
            }
        }
        val buttonColor = if (enabled) warm else RadiolaColors.surface
        val pulse = if (enabled && action == PlaybackAction.PAUSED) {
            rememberInfiniteTransition(label = "Receiver pause").animateFloat(
                initialValue = 0f, targetValue = .30f,
                animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                label = "Button dimming",
            )
        } else null
        Box(
            Modifier.weight(1f).fillMaxHeight().border(.65.dp, RadiolaColors.border.copy(alpha = .65f), shape).clip(shape)
                .drawBehind {
                    drawRect(buttonColor)
                    if (pulse != null) drawRect(Color.Black, alpha = pulse.value)
                }
                .semantics { contentDescription = actionDescription }
                .clickable(enabled = enabled, onClick = onAction),
            contentAlignment = Alignment.Center,
        ) {
            AdaptiveButtonLabel(actionLabel, if (enabled) RadiolaColors.onPrimary else muted)
        }
    }
}
