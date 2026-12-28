package com.example.sdr.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.ui.theme.RadiolaColors

internal enum class ServerFilter(val source: ReceiverSource? = null) {
    ALL, WEB_SDR(ReceiverSource.WEB_SDR), OPEN_WEB_RX(ReceiverSource.OPEN_WEB_RX),
    KIWI_SDR(ReceiverSource.KIWI_SDR), FAVORITES
}

@Composable
internal fun ServerControls(
    filters: Map<ServerFilter, List<InternetServer>>,
    filter: ServerFilter,
    onAdd: () -> Unit,
    onFilter: (ServerFilter) -> Unit,
) {
    val shape = RoundedCornerShape(4.dp)
    Row(Modifier.fillMaxWidth().height(30.dp).background(RadiolaColors.surface).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (option in ServerFilter.entries) {
                val active = option == filter
                val count = filters.getValue(option).size
                val background = if (active) RadiolaColors.primaryTint else Color.Transparent
                if (option == ServerFilter.FAVORITES) {
                    ServerHeart(active, Modifier.height(22.dp).widthIn(min = 42.dp).background(background, shape), count) {
                        onFilter(if (active) ServerFilter.ALL else option)
                    }
                } else {
                    val label = when (option) {
                        ServerFilter.ALL -> stringResource(R.string.ui_all)
                        ServerFilter.OPEN_WEB_RX -> "OWRX"
                        else -> requireNotNull(option.source).storedValue
                    }
                    Text("$label: $count", fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
                        color = if (active) RadiolaColors.primary else RadiolaColors.secondaryText,
                        modifier = Modifier.clip(shape).background(background)
                            .clickable { onFilter(option) }.padding(horizontal = 6.dp, vertical = 4.dp))
                }
            }
        }
        TextButton(onClick = onAdd, modifier = Modifier.height(22.dp), shape = shape,
            colors = ButtonDefaults.textButtonColors(containerColor = RadiolaColors.primary, contentColor = RadiolaColors.onPrimary),
            contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(painterResource(R.drawable.ic_map_zoom_in), null, Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.server_add), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
        }
    }
}
