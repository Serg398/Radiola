package com.example.sdr.ui.map

import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.websdr.ServerGroups

internal fun serverFilters(
    groups: ServerGroups,
    personal: List<InternetServer> = emptyList(),
    favorites: List<InternetServer> = groups.favorites,
): Map<ServerFilter, List<InternetServer>> {
    val bySource = groups.ordered.groupBy { it.source }
    return ServerFilter.entries.associateWith { filter ->
        when (filter) {
            ServerFilter.ALL -> groups.ordered
            ServerFilter.FAVORITES -> favorites
            ServerFilter.PERSONAL -> personal
            else -> bySource[filter.source].orEmpty()
        }
    }
}

// Keep the order of the catalogue (favorites first). Only identical positions share a marker.
internal fun serverSites(servers: List<InternetServer>): List<List<InternetServer>> =
    servers.asSequence().filter { it.located }.groupBy { it.lon to it.lat }.values.toList()
