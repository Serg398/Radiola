package com.example.sdr.sources.rtltcp

import android.os.ParcelFileDescriptor
import com.example.sdr.NativeSdr
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.InetAddress
import java.util.concurrent.*

/** Only handshake/control use Kotlin. Native reads IQ directly from a duplicated socket descriptor. */
internal class RtlTcpConnection(private val resolve: (String) -> InetAddress = InetAddress::getByName) {
    private val socket = Socket()
    @Volatile private var resolution: Future<InetAddress>? = null
    @Volatile private var cancelled = false
    val closed get() = cancelled || socket.isClosed
    fun open(endpoint: RtlTcpEndpoint, frequencyHz: Long): Int {
        check(!cancelled) { "RTL-TCP connection cancelled" }
        socket.tcpNoDelay = true
        socket.receiveBufferSize = 256 * 1024
        socket.soTimeout = 15_000 // rtl_tcp can take ~5 s to release its previous client.
        val lookup = try { dns.submit<InetAddress> { resolve(endpoint.host) } }
            catch (_: RejectedExecutionException) { throw IOException("RTL-TCP DNS resolver is busy") }
        resolution = lookup
        try {
            if (cancelled) lookup.cancel(true)
            val address = try { lookup.get(5, TimeUnit.SECONDS) }
                catch (_: TimeoutException) { throw java.net.SocketTimeoutException("RTL-TCP DNS lookup timed out") }
            socket.connect(InetSocketAddress(address, endpoint.port), 5000)
        } finally { resolution = null; lookup.cancel(true); dns.purge() }
        val header = ByteArray(12)
        try {
            DataInputStream(socket.getInputStream()).readFully(header)
        } catch (error: EOFException) {
            throw IOException("RTL-TCP server disconnected before sending the full header", error)
        }
        val information = RtlTcpHeader.parse(header)
        check(!cancelled) { "RTL-TCP connection cancelled" }
        return ParcelFileDescriptor.fromSocket(socket).use { descriptor ->
            NativeSdr.startTcpStream(descriptor.fd, frequencyHz, information.tunerType, information.gainCount)
        }
    }
    fun close() { cancelled = true; resolution?.cancel(true); runCatching { socket.close() } }
    private companion object {
        // DNS implementations may ignore interruption. Bound workers and pending lookups across retries.
        val dns = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, ArrayBlockingQueue(2),
            ThreadFactory { task -> Thread(task, "RtlTcpDns").apply { isDaemon = true } })
            .apply { allowCoreThreadTimeOut(true) }
    }
}
