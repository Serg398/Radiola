package com.example.sdr.sources.rtltcp

import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Network transport independent of Android and USB, for protocol/slow-client tests. */
internal interface RtlTcpServerBackend {
    val tuner: Int
    val gainCount: Int
    fun begin(): Int
    fun read(output: ByteBuffer): Int
    fun command(command: Int, value: Long): Int
    fun cancel()
    fun end()
}

internal class RtlTcpServerEngine(private val backend: RtlTcpServerBackend,
    private val onClient: (String?) -> Unit,
    private val onError: (String) -> Unit,
    private val onListenerFailure: (String) -> Unit,
    private val openListener: () -> ServerSocketChannel = { ServerSocketChannel.open() },
) {
    private val running = AtomicBoolean()
    private val client = AtomicReference<SocketChannel?>()
    private var listener: ServerSocketChannel? = null
    private var acceptThread: Thread? = null
    @Volatile private var clientThread: Thread? = null
    val sentBytes = AtomicLong()
    val pendingBytes = AtomicLong()
    var port = 0; private set

    fun start(port: Int) {
        check(!running.get())
        val socket = openListener()
        try {
            socket.socket().reuseAddress = true
            socket.bind(InetSocketAddress(port), 1)
            this.port = (socket.localAddress as InetSocketAddress).port
        } catch (error: Exception) {
            socket.close()
            throw error
        }
        listener = socket; running.set(true)
        acceptThread = thread(name = "RtlTcpAccept") {
            try {
                while (running.get()) {
                    val accepted = socket.accept()
                    if (!running.get() || !client.compareAndSet(null, accepted)) { accepted.close(); continue }
                    clientThread = thread(name = "RtlTcpSend") { serve(accepted) }
                }
            } catch (error: Exception) {
                if (running.getAndSet(false)) {
                    runCatching { socket.close() }
                    onListenerFailure(error.message ?: "Accept failed")
                }
            }
        }
    }
    fun stop() {
        running.set(false)
        runCatching { listener?.close() }
        runCatching { client.get()?.close() }
        backend.cancel()
        acceptThread?.takeUnless { it === Thread.currentThread() }?.join()
        clientThread?.takeUnless { it === Thread.currentThread() }?.join()
        acceptThread = null; clientThread = null; listener = null
    }
    private fun serve(socket: SocketChannel) {
        val alive = AtomicBoolean(true)
        var commands: Thread? = null
        try {
            if (!running.get()) return
            socket.configureBlocking(false)
            socket.socket().tcpNoDelay = true
            sentBytes.set(0)
            Selector.open().use { writable ->
                socket.register(writable, SelectionKey.OP_WRITE)
                fun write(buffer: ByteBuffer, iq: Boolean = false) {
                    var lastProgress = System.nanoTime()
                    while (buffer.hasRemaining() && running.get() && alive.get()) {
                        val written = socket.write(buffer)
                        if (iq) pendingBytes.set(buffer.remaining().toLong())
                        if (written > 0) { lastProgress = System.nanoTime(); continue }
                        check(System.nanoTime() - lastProgress < 5_000_000_000) { "Client stopped reading IQ" }
                        writable.select(100); writable.selectedKeys().clear()
                    }
                }
                val header = ByteBuffer.allocate(12).put(byteArrayOf(82,84,76,48))
                    .putInt(backend.tuner).putInt(backend.gainCount)
                header.flip(); write(header)
                if (!running.get() || !alive.get()) return
                check(backend.begin() == 0) { "Cannot start USB capture" }
                if (!running.get()) { backend.cancel(); return }
                onClient(socket.remoteAddress.toString().removePrefix("/"))
                commands = thread(name = "RtlTcpCommands") {
                    try { receiveCommands(socket, alive) }
                    catch (error: Exception) { if (running.get() && alive.get()) onError(error.message ?: "Command stream failed") }
                    finally { alive.set(false); runCatching { socket.close() }; backend.cancel() }
                }
                val iq = ByteBuffer.allocateDirect(32768)
                while (running.get() && alive.get()) {
                    iq.clear()
                    val count = backend.read(iq)
                    check(count >= 0) { "USB capture stopped: $count" }
                    if (count == 0) { Thread.sleep(2); continue }
                    iq.position(0); iq.limit(count)
                    pendingBytes.set(count.toLong())
                    write(iq, iq = true)
                    if (!iq.hasRemaining()) sentBytes.addAndGet(count.toLong())
                }
            }
        } catch (error: Exception) {
            if (running.get() && alive.get()) onError(error.message ?: "Client disconnected")
        } finally {
            pendingBytes.set(0)
            alive.set(false); runCatching { socket.close() }; backend.cancel()
            commands?.join()
            backend.end()
            // Publish the disconnect before another client can take the slot.
            onClient(null)
            client.compareAndSet(socket, null)
        }
    }
    private fun receiveCommands(socket: SocketChannel, alive: AtomicBoolean) {
        Selector.open().use { readable ->
            socket.register(readable, SelectionKey.OP_READ)
            val bytes = ByteBuffer.allocate(4096)
            while (running.get() && alive.get()) {
                val count = socket.read(bytes)
                if (count < 0) return
                if (count == 0) { readable.select(100); readable.selectedKeys().clear(); continue }
                bytes.flip()
                var frequency: Long? = null
                fun flushFrequency() { frequency?.let { backend.command(1, it) }; frequency = null }
                while (bytes.remaining() >= 5) {
                    val command = bytes.get().toInt() and 255
                    val value = bytes.int.toLong() and 0xffffffffL
                    if (command == 1) frequency = value
                    else { flushFrequency(); backend.command(command, value) }
                }
                bytes.compact(); flushFrequency()
            }
        }
    }
}
