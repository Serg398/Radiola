package com.example.sdr.sources

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.PersonalServers
import com.example.sdr.sources.websdr.ServerFavorites
import com.example.sdr.sources.websdr.serverAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class SavedServers(context: Context, initial: LocalCatalog = readLocalServers(context)) {
    var imported by mutableStateOf(initial)
    val personal = PersonalServers(context)
    val webStars = ServerFavorites(context, ReceiverSource.WEB_SDR)
    val rxStars = ServerFavorites(context, ReceiverSource.OPEN_WEB_RX)
    val kiwiStars = ServerFavorites(context, ReceiverSource.KIWI_SDR)

    // Keep legacy favorites accessible without adding them to the user's personal list.
    fun favorites(public: List<InternetServer>, own: List<InternetServer>): List<InternetServer> {
        val starsBySource = listOf(webStars, rxStars, kiwiStars)
        val total = starsBySource.sumOf { it.urls.size }
        if (public.size == total) return public
        val result = public.associateByTo(linkedMapOf()) { it.key }
        for (entry in own) result.putIfAbsent(entry.key, entry)
        if (result.size < total) {
            for (stars in starsBySource) {
                for (url in stars.urls.sorted()) {
                    val key = serverKey(stars.source, url)
                    if (key in result || key in imported.hiddenKeys) continue
                    val address = serverAddress(url) ?: continue
                    result[key] = InternetServer(address.toString(), address.host, "", Float.NaN, Float.NaN,
                        null, emptyList(), stars.source)
                }
            }
        }
        return result.values.toList()
    }

    fun stars(server: InternetServer) = when (server.source) {
        ReceiverSource.KIWI_SDR -> kiwiStars
        ReceiverSource.OPEN_WEB_RX -> rxStars
        else -> webStars
    }

    fun inDirectory(server: InternetServer) =
        server.key in imported.hiddenKeys || imported.online.any { it.key == server.key }

    fun save(previous: InternetServer?, server: InternetServer) {
        if (previous == null) {
            personal.save(listOf(server) + personal.entries)
            return
        }
        personal.save(personal.entries.map { if (it.key == previous.key) server else it })
        if (previous.key != server.key && !inDirectory(previous) && stars(previous).contains(previous.url)) {
            stars(previous).toggle(previous.url)
            if (!stars(server).contains(server.url)) stars(server).toggle(server.url)
        }
    }

    fun remove(server: InternetServer) {
        personal.save(personal.entries.filterNot { it.key == server.key })
        if (inDirectory(server)) return
        val stars = stars(server)
        if (stars.contains(server.url)) stars.toggle(server.url)
    }
}

internal enum class CatalogRefresh { UPDATED, UNCHANGED, FAILED, SKIPPED }

internal class ServerCatalog(private val context: Context) {
    var saved by mutableStateOf<SavedServers?>(null)
        private set

    private val lock = Mutex()
    private val directory by lazy { CatalogDownload(context.noBackupFilesDir) }
    private var nextCheck = 0L

    var refreshing by mutableStateOf(false)
        private set

    suspend fun load(force: Boolean = false): CatalogRefresh {
        if (force && lock.isLocked) return CatalogRefresh.SKIPPED
        return lock.withLock { loadLocked(force) }
    }

    private suspend fun loadLocked(force: Boolean): CatalogRefresh {
        val stores = saved ?: withContext(Dispatchers.IO) {
            SavedServers(context, directory.cached() ?: readLocalServers(context))
        }.also { saved = it }
        if (!force && SystemClock.elapsedRealtime() < nextCheck) return CatalogRefresh.SKIPPED

        refreshing = true
        try {
            val current = stores.imported
            val updated = withContext(Dispatchers.IO) { directory.refresh(current) }
            nextCheck = SystemClock.elapsedRealtime() + if (updated == null) 60_000L else 3_600_000L
            if (updated == null) return CatalogRefresh.FAILED
            if (updated === current) return CatalogRefresh.UNCHANGED
            stores.imported = updated
            return CatalogRefresh.UPDATED
        } finally {
            refreshing = false
        }
    }
}
