package com.example.sdr.ui.map

import com.example.sdr.sources.InternetServer

// Keep the order of the catalogue (favorites first). Only identical positions share a marker.
internal fun serverSites(servers: List<InternetServer>): List<List<InternetServer>> =
    servers.asSequence().filter { it.located }.groupBy { it.lon to it.lat }.values.toList()
