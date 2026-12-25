package com.example.sdr

import com.example.sdr.sources.websdr.ServerGroups
import com.example.sdr.ui.map.ServerFilter
import com.example.sdr.ui.map.serverFilters
import com.example.sdr.ui.map.serverSites
import com.example.sdr.sources.DirectorySnapshot
import com.example.sdr.sources.DirectoryState
import com.example.sdr.sources.InternetServer
import com.example.sdr.sources.isFresh
import com.example.sdr.sources.mergeServers
import com.example.sdr.sources.receiverBase
import com.example.sdr.sources.retryDirectoryIo
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.example.sdr.receiver.ReceiverSource
import com.example.sdr.sources.websdr.serverAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerGroupsTest {
    private val servers = listOf("a", "b", "c", "d").map {
        InternetServer("https://$it", it, "", 0f, 0f, null, emptyList())
    }

    @Test fun favoritesAreFirstAndPreserveDirectoryOrder() {
        val groups = ServerGroups(servers, setOf(servers[3].key, "missing", servers[1].key))
        assertEquals(listOf("b", "d"), groups.favorites.map { it.name })
        assertEquals(listOf("b", "d", "a", "c"), groups.ordered.map { it.name })
    }

    @Test fun mapFiltersKeepFavoritesFirstAndGroupOnlyVisibleServers() {
        val kiwi = servers[0].copy(source = ReceiverSource.KIWI_SDR)
        val rx = servers[1].copy(source = ReceiverSource.OPEN_WEB_RX)
        val own = servers[2].copy(lat = Float.NaN)
        val groups = ServerGroups(listOf(rx, own, kiwi), setOf(kiwi.key))
        val views = serverFilters(groups, listOf(own))
        assertEquals(listOf(kiwi, rx), serverSites(views.getValue(ServerFilter.ALL)).single())
        assertEquals(listOf(kiwi), views[ServerFilter.FAVORITES])
        assertEquals(listOf(kiwi), views[ServerFilter.KIWI_SDR])
        assertEquals(listOf(rx), views[ServerFilter.OPEN_WEB_RX])
        assertEquals(listOf(own), views[ServerFilter.PERSONAL])
        assertEquals(0, serverSites(views.getValue(ServerFilter.PERSONAL)).size)
    }

    @Test fun emptySelectionKeepsDirectory() {
        val groups = ServerGroups(servers, emptySet())
        assertEquals(servers, groups.ordered)
        assertEquals(0, groups.favorites.size)
    }

    @Test fun equalUrlsDoNotShareFavoritesAcrossProtocols() {
        val web = servers.first()
        val rx = web.copy(source = ReceiverSource.OPEN_WEB_RX)
        val groups = ServerGroups(listOf(web, rx), setOf(rx.key))
        assertEquals(listOf(rx), groups.favorites)
        assertEquals(listOf(rx, web), groups.ordered)
    }

    @Test fun normalizeUserAddress() {
        assertEquals("http://192.168.1.2:8073/", serverAddress("192.168.1.2:8073")?.toString())
        assertEquals("https://example.org/rx/", serverAddress("https://example.org/rx/?f=7100#x")?.toString())
        assertEquals(null, serverAddress("https://login:password@example.org"))
        assertEquals(null, serverAddress("file:///tmp/test"))
    }

    @Test fun prefixAndPageResolveProtocolEndpoints() {
        for (path in listOf("/radio/rx", "/radio/rx/", "/radio/rx/index.html?f=1")) {
            val base = requireNotNull(serverAddress("https://example.org$path")).receiverBase()
            assertEquals("/radio/rx/ws/", base.resolve("ws/")?.encodedPath)
            assertEquals("/radio/rx/tmp/bandinfo.js", base.resolve("tmp/bandinfo.js")?.encodedPath)
        }
    }

    @Test fun aliasKeepsLiveDataAndDoesNotReplaceOtherProtocol() {
        val listed = servers.first().copy(users = 20)
        val own = listed.copy(name = "Mine", url = listed.url + "/", lat = Float.NaN, users = null)
        val other = listed.copy(source = ReceiverSource.OPEN_WEB_RX)
        val public = listOf(listed, other)
        val merged = mergeServers(public, listOf(own))
        assertEquals(listOf(listed.copy(name = "Mine", url = own.url), other), merged)
        assertEquals(public, mergeServers(public, emptyList()))
    }

    @Test fun cachedDataExpiresAndRejectsClockRollback() {
        val snapshot = DirectorySnapshot(servers, 50)
        assertEquals(true, snapshot.isFresh(120_050))
        assertEquals(false, snapshot.isFresh(120_051))
        assertEquals(false, snapshot.isFresh(49))
    }

    @Test fun staleServersStayVisibleThroughoutRetriesAndAfterFailure() = runBlocking {
        val waits = mutableListOf<Long>()
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val state = DirectoryState(cached = { DirectorySnapshot(servers, 0L) }) {
            started.complete(Unit)
            release.await()
            retryDirectoryIo(pause = { waits.add(it) }) {
                calls++
                throw SocketTimeoutException()
            }
        }
        val load = launch { state.load(false) }
        started.await()
        assertEquals(servers, state.receivers)
        assertEquals(true, state.loading)
        state.load(false)
        release.complete(Unit)
        load.join()
        assertEquals(3, calls)
        assertEquals(listOf(3000L, 10000L), waits)
        assertEquals(true, state.failed)
        assertEquals(true, state.hasSnapshot)
        assertEquals(servers, state.receivers)
    }

    @Test fun freshCacheSkipsNetworkAndManualRefreshStopsAfterSuccess() = runBlocking {
        var calls = 0
        val state = DirectoryState(cached = { DirectorySnapshot(servers, System.currentTimeMillis()) }) {
            retryDirectoryIo(pause = {}) {
                if (++calls == 1) throw SocketTimeoutException()
                DirectorySnapshot(servers.take(1), System.currentTimeMillis())
            }
        }
        state.load(false)
        assertEquals(0, calls)
        state.load(true)
        assertEquals(2, calls)
        assertEquals(servers.take(1), state.receivers)
        assertEquals(false, state.failed)
    }

    @Test fun reopeningDoesNotDuplicateDownloadsAndRefreshRetainsDataOnError() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val state = DirectoryState {
            calls++
            if (calls > 1) error("Offline")
            started.complete(Unit)
            release.await()
            DirectorySnapshot(servers, System.currentTimeMillis())
        }
        val request = launch { state.load(false) }
        started.await()
        state.load(false)
        release.complete(Unit)
        request.join()
        state.load(false)
        assertEquals(1, calls)
        state.load(true)
        assertEquals(2, calls)
        assertEquals(true, state.failed)
        assertEquals(false, state.loading)
        assertEquals(servers, state.receivers)
    }
}
