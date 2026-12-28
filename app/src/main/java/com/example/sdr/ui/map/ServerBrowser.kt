package com.example.sdr.ui.map

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sdr.R
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.ServerCatalog
import com.example.sdr.sources.serverKey
import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.ui.theme.RadiolaColors

@Composable
internal fun ServerBrowser(
    directories: ServerCatalog,
    receiving: Boolean,
    modifier: Modifier = Modifier,
    selectedReceiverUrl: String? = null,
    source: ReceiverSource = ReceiverSource.WEB_SDR,
    onReceiverSelected: (InternetServer) -> Unit = {},
    onServerRemoved: (InternetServer) -> Unit = {},
) {
    LaunchedEffect(directories) { directories.load() }
    val stores = directories.saved ?: return
    val entries = stores.personal.entries
    val favoriteKeys = remember(entries, stores.webStars.urls, stores.rxStars.urls, stores.kiwiStars.urls) {
        entries.filter { stores.stars(it).contains(it.url) }.mapTo(hashSetOf()) { it.key }
    }
    val filters = remember(entries, favoriteKeys) { serverFilters(ServerGroups(entries, favoriteKeys)) }
    var filter by rememberSaveable { mutableStateOf(ServerFilter.ALL) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<InternetServer?>(null) }
    val selected = selectedReceiverUrl?.let { serverKey(source, it) }
    val state = rememberLazyListState()
    val visible = filters.getValue(filter)

    if (adding || editing != null) PersonalServerDialog(editing, entries, onClose = {
        adding = false
        editing = null
    }) { receiver ->
        val previous = editing
        stores.save(previous, receiver)
        adding = false
        editing = null
        if (previous == null) {
            filter = ServerFilter.ALL
            if (!receiving) onReceiverSelected(receiver)
            state.requestScrollToItem(favoriteKeys.size)
        } else {
            if (previous.key == selected) onReceiverSelected(receiver)
            if (filter.source != null && filter.source != receiver.source) filter = ServerFilter.ALL
        }
    }

    Column(modifier) {
        ServerControls(filters, filter, onAdd = { adding = true }) {
            filter = it
            state.requestScrollToItem(0)
        }
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                val message = when {
                    entries.isEmpty() -> R.string.local_servers_empty
                    filter == ServerFilter.FAVORITES -> R.string.server_favorites_empty
                    else -> R.string.ui_no_receivers
                }
                Text(stringResource(message), color = RadiolaColors.secondaryText, fontSize = 12.sp)
            }
        } else ServerList(
            receivers = visible,
            selected = selected,
            state = state,
            favoriteKeys = favoriteKeys,
            onEdit = { editing = it },
            onRemove = { stores.remove(it); onServerRemoved(it) },
            onToggleFavorite = {
                if (state.firstVisibleItemIndex == 0) state.requestScrollToItem(0)
                stores.stars(it).toggle(it.url)
            },
            onSelect = onReceiverSelected,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
