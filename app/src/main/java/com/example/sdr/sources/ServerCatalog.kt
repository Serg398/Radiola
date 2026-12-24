package com.example.sdr.sources

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.PersonalServers
import com.example.sdr.sources.websdr.ServerFavorites
import com.example.sdr.sources.websdr.WebSdrDirectory
import kotlinx.coroutines.*

internal fun DirectorySnapshot.isFresh(now: Long) = now - updatedAt in 0L..120_000L

internal fun mergeServers(public: List<InternetServer>, personal: List<InternetServer>): List<InternetServer> {
    if (personal.isEmpty()) return public
    val byKey = public.associateBy { it.key }
    val ownKeys = personal.mapTo(hashSetOf()) { it.key }
    return buildList {
        for (own in personal) {
            val listed = byKey[own.key]
            add(listed?.copy(name = own.name, url = own.url) ?: own)
        }
        public.filterNotTo(this) { it.key in ownKeys }
    }
}

internal class DirectoryState(
    private val initial: List<InternetServer> = emptyList(),
    private val cached: () -> DirectorySnapshot? = { null },
    private val fetch: suspend () -> DirectorySnapshot,
) {
    private var snapshot by mutableStateOf<DirectorySnapshot?>(null)
    val hasSnapshot get() = snapshot != null
    val receivers get() = snapshot?.receivers ?: initial
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun load(force: Boolean) {
        if (loading || (!force && snapshot?.isFresh(System.currentTimeMillis()) == true)) return
        loading = true
        failed = false
        try {
            if (snapshot == null) snapshot = withContext(Dispatchers.IO) { cached() }
            if (force || snapshot?.isFresh(System.currentTimeMillis()) != true) {
                snapshot = withContext(Dispatchers.IO) { fetch() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
}

internal class SavedServers(context: Context) {
    val personal = PersonalServers(context)
    val webStars = ServerFavorites(context, ReceiverSource.WEB_SDR)
    val rxStars = ServerFavorites(context, ReceiverSource.OPEN_WEB_RX)
    val kiwiStars = ServerFavorites(context, ReceiverSource.KIWI_SDR)

    fun stars(server: InternetServer) = when (server.source) {
        ReceiverSource.KIWI_SDR -> kiwiStars
        ReceiverSource.OPEN_WEB_RX -> rxStars
        else -> webStars
    }

    fun save(previous: InternetServer?, server: InternetServer) {
        if (previous == null) {
            personal.save(listOf(server) + personal.entries)
            return
        }
        personal.save(personal.entries.map { if (it.key == previous.key) server else it })
        if (previous.key != server.key && stars(previous).contains(previous.url)) {
            stars(previous).toggle(previous.url)
            if (!stars(server).contains(server.url)) stars(server).toggle(server.url)
        }
    }

    fun remove(server: InternetServer, stillListed: Boolean) {
        personal.save(personal.entries.filterNot { it.key == server.key })
        val stars = stars(server)
        if (!stillListed && stars.contains(server.url)) stars.toggle(server.url)
    }
}

// Owned by the process-wide receiver. A tab switch must not restart an in-flight download.
internal class ServerCatalog(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val directory = WebSdrDirectory(context)
    val web = DirectoryState(cached = directory::cached, fetch = directory::fetch)
    private val sharedStore = SdrListStore(context.filesDir.resolve("sdrlist.json"), context.filesDir.resolve("openwebrx-sdrlist.json"))
    val sdrList = DirectoryState(listOf(SdrListDirectory.defaultReceiver), sharedStore::cached, sharedStore::fetch)
    var saved by mutableStateOf<SavedServers?>(null)
        private set

    init {
        scope.launch { saved = withContext(Dispatchers.IO) { SavedServers(context) } }
    }

    fun load(force: Boolean = false) {
        scope.launch { web.load(force) }
        scope.launch { sdrList.load(force) }
    }
}
