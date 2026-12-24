package com.example.sdr.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.remember
import com.example.sdr.receiver.ReceiverSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.sources.DirectoryState
import com.example.sdr.sources.InternetServer
import com.example.sdr.ui.theme.RadiolaColors
import java.util.Locale
import kotlin.math.min

internal enum class ServerFilter(val source: ReceiverSource? = null) {
    ALL, WEB_SDR(ReceiverSource.WEB_SDR), OPEN_WEB_RX(ReceiverSource.OPEN_WEB_RX),
    KIWI_SDR(ReceiverSource.KIWI_SDR), FAVORITES, PERSONAL
}

internal val MapBarHeight = 26.dp
private val mapPanelColor get() = RadiolaColors.surface.copy(alpha = .78f)
private val MapInfoCardWidth = 210.dp
@Composable
internal fun MapAction(icon: Int, label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(painterResource(icon), stringResource(label), tint = RadiolaColors.primary)
    }
}

@Composable
internal fun ReceiverDetailsPanel(receiver: InternetServer, favorite: Boolean, onToggleFavorite: () -> Unit) {
    val warm = RadiolaColors.primary
    val muted = RadiolaColors.secondaryText
    val receiverName = receiver.name
    val location = receiver.location
    Column(
        Modifier.width(MapInfoCardWidth)
            .background(mapPanelColor)
            .padding(vertical = 6.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(receiverName, modifier = Modifier.weight(1f), color = warm, fontSize = 12.sp, lineHeight = 15.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                ServerHeart(favorite, Modifier.size(30.dp), onClick = onToggleFavorite)
            }
            val details = listOfNotNull(receiver.source.storedValue, location.takeIf { it.isNotBlank() && !it.equals(receiverName, ignoreCase = true) },
                if (receiver.maxUsers != null) receiver.occupancy else receiver.users?.let { stringResource(R.string.ui_listener_count, it) }).joinToString(" · ")
            if (details.isNotBlank()) Text(details, color = RadiolaColors.text, fontSize = 11.sp,
                lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(receiver.url, color = muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (receiver.bands.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp)
                .background(RadiolaColors.border.copy(alpha = .6f)))
            val mhz = stringResource(R.string.ui_mhz)
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(receiver.bands) { band ->
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(remember(band, mhz) {
                            String.format(Locale.US, "%.3f–%.3f %s", band.lowMHz, band.highMHz, mhz)
                        }, color = RadiolaColors.text, fontSize = 11.sp, lineHeight = 14.sp)
                        if (band.antenna.isNotBlank()) Text(band.antenna,
                            color = muted, fontSize = 10.sp, lineHeight = 13.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogFilter(label: String, directory: DirectoryState?, selected: Boolean, count: Int? = null, onClick: () -> Unit) {
    val text = when {
        directory == null -> label
        directory.loading && !directory.hasSnapshot -> "$label:"
        directory.failed && !directory.hasSnapshot -> "$label: " + stringResource(R.string.catalog_offline)
        else -> "$label: ${count ?: directory.receivers.size}"
    }
    Row(
        modifier = Modifier.clip(RoundedCornerShape(4.dp))
            .background(if (selected) RadiolaColors.primaryTint else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
            color = when {
                directory?.failed == true -> RadiolaColors.warning
                selected -> RadiolaColors.primary
                else -> RadiolaColors.secondaryText
            })
        if (directory?.loading == true) {
            CircularProgressIndicator(Modifier.size(11.dp), color = RadiolaColors.primary, strokeWidth = 1.5.dp)
        }
    }
}

@Composable
internal fun MapFrame(
    modifier: Modifier,
    filter: ServerFilter,
    web: DirectoryState,
    rx: DirectoryState,
    onAdd: () -> Unit,
    onFilter: (ServerFilter) -> Unit,
    favoriteCount: Int,
    personalCount: Int,
    loading: Boolean,
    listMode: Boolean,
    onRefresh: () -> Unit,
    onToggleList: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    val accent = RadiolaColors.primary
    Box(modifier.clip(shape).border(1.dp, RadiolaColors.border, shape)) {
        val background = Brush.verticalGradient(listOf(
            RadiolaColors.adaptive(Color(0xFFEAF2FC), Color(0xFF111D24)),
            RadiolaColors.adaptive(Color(0xFFDFEBFA), Color(0xFF080F15)),
        ))
        Box(Modifier.fillMaxSize().clipToBounds().background(background), content = content)
        Row(
            Modifier.fillMaxWidth().height(MapBarHeight).background(RadiolaColors.surface)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CatalogFilter(stringResource(R.string.ui_all), null, filter == ServerFilter.ALL) { onFilter(ServerFilter.ALL) }
                CatalogFilter("WebSDR", web, filter == ServerFilter.WEB_SDR) { onFilter(ServerFilter.WEB_SDR) }
                val kiwiCount = remember(rx.receivers) {
                    rx.receivers.count { it.source == ReceiverSource.KIWI_SDR }
                }
                CatalogFilter("OWRX", rx, filter == ServerFilter.OPEN_WEB_RX, rx.receivers.size - kiwiCount) { onFilter(ServerFilter.OPEN_WEB_RX) }
                CatalogFilter("KiwiSDR", rx, filter == ServerFilter.KIWI_SDR, kiwiCount) { onFilter(ServerFilter.KIWI_SDR) }
                if (personalCount > 0) {
                    val personalOnly = filter == ServerFilter.PERSONAL
                    CatalogFilter(stringResource(R.string.personal_server_count, personalCount), null, personalOnly) {
                        onFilter(if (personalOnly) ServerFilter.ALL else ServerFilter.PERSONAL)
                    }
                }
                Box(Modifier.width(1.dp).height(12.dp).background(RadiolaColors.border))
                val favoritesOnly = filter == ServerFilter.FAVORITES
                ServerHeart(favoritesOnly, Modifier.height(22.dp).widthIn(min = 42.dp)
                    .background(if (favoritesOnly) RadiolaColors.primaryTint else Color.Transparent, RoundedCornerShape(4.dp)),
                    count = favoriteCount) {
                    onFilter(if (favoritesOnly) ServerFilter.ALL else ServerFilter.FAVORITES)
                }
            }
            IconButton(onClick = onAdd, modifier = Modifier.size(26.dp)) {
                Icon(painterResource(R.drawable.ic_map_zoom_in), stringResource(R.string.add_server_title), tint = accent)
            }
            val actionShape = RoundedCornerShape(4.dp)
            TextButton(
                onClick = onRefresh,
                enabled = !loading,
                modifier = Modifier.height(20.dp),
                shape = actionShape,
                colors = ButtonDefaults.textButtonColors(
                    containerColor = accent, contentColor = RadiolaColors.onPrimary,
                    disabledContainerColor = RadiolaColors.primaryTint, disabledContentColor = RadiolaColors.secondaryText,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_map_refresh), contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.ui_refresh), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            }
            TextButton(
                onClick = onToggleList,
                modifier = Modifier.height(20.dp),
                shape = actionShape,
                colors = ButtonDefaults.textButtonColors(containerColor = RadiolaColors.primaryTint, contentColor = accent),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(stringResource(if (listMode) R.string.ui_map else R.string.ui_list),
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
            }
        }
    }
}
