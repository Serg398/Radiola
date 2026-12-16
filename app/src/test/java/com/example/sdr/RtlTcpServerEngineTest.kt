package com.example.sdr

import com.example.sdr.sources.rtltcp.RtlTcpServerBackend
import com.example.sdr.sources.rtltcp.RtlTcpServerEngine
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class RtlTcpServerEngineTest {
    private class Backend : RtlTcpServerBackend {
        override val tuner = 6
        override val gainCount = 29
        val alive = AtomicBoolean()
        val ended = AtomicInteger()
        val commands = CopyOnWriteArrayList<Pair<Int, Long>>()
        override fun begin(): Int { alive.set(true); return 0 }
        override fun read(output: ByteBuffer): Int {
            if (!alive.get()) return -121
            repeat(32768) { output.put((it and 255).toByte()) }
            return 32768
        }
        override fun command(command: Int, value: Long): Int {
            commands += command to value
            if (command == 1) Thread.sleep(20)
            return 0
        }
        override fun cancel() { alive.set(false) }
        override fun end() { alive.set(false); ended.incrementAndGet() }
    }
    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue(condition())
    }
    private fun header(socket: Socket) {
        socket.soTimeout = 2000
        val input = DataInputStream(socket.getInputStream())
        assertEquals(0x52544c30, input.readInt())
        assertEquals(6, input.readInt()); assertEquals(29, input.readInt())
    }
    @Test fun listenerFailureIsFatalAndReleasesPortAndActiveClient() {
        val backend = Backend()
        val listener = java.nio.channels.ServerSocketChannel.open()
        val fatal = CopyOnWriteArrayList<String>()
        val errors = CopyOnWriteArrayList<String>()
        val engine = RtlTcpServerEngine(backend, {}, errors::add, fatal::add) { listener }
        engine.start(0)
        try {
            Socket("127.0.0.1", engine.port).use { client ->
                header(client)
                await { backend.alive.get() }
                listener.close()
                await { fatal.size == 1 }
                engine.stop()
                assertFalse(backend.alive.get())
                assertEquals(1, backend.ended.get())
                assertTrue(errors.isEmpty())
            }
            val replacement = RtlTcpServerEngine(backend, {}, errors::add, fatal::add)
            try {
                replacement.start(engine.port)
                Socket("127.0.0.1", engine.port).use { header(it) }
            } finally { replacement.stop() }
            assertEquals(1, fatal.size)
        } finally { engine.stop() }
    }

    @Test fun headerIqFragmentedCommandsAndSecondClientRejection() {
        val backend = Backend()
        val errors = CopyOnWriteArrayList<String>()
        val engine = RtlTcpServerEngine(backend, {}, errors::add, errors::add)
        engine.start(0)
        try {
            Socket("127.0.0.1", engine.port).use { socket ->
                header(socket)
                val iq = ByteArray(32768)
                DataInputStream(socket.getInputStream()).readFully(iq)
                for (i in iq.indices) assertEquals((i and 255).toByte(), iq[i])
                val command = byteArrayOf(1, 6, 79, 102, 0)
                socket.getOutputStream().write(command, 0, 2)
                Thread.sleep(15)
                socket.getOutputStream().write(command, 2, 3)
                await { backend.commands.contains(1 to 105_866_752L) }
                Socket("127.0.0.1", engine.port).use { second ->
                    second.soTimeout = 1000; assertEquals(-1, second.getInputStream().read())
                }
            }
            await { backend.ended.get() == 1 }
            Socket("127.0.0.1", engine.port).use { header(it) }
        } finally { engine.stop() }
        assertEquals(2, backend.ended.get())
    }
    @Test fun frequencyBurstCoalescesAndPreservesOtherCommands() {
        val backend = Backend()
        val engine = RtlTcpServerEngine(backend, {}, {}, {})
        engine.start(0)
        try {
            Socket("127.0.0.1", engine.port).use { socket ->
                header(socket)
                val bytes = java.io.ByteArrayOutputStream()
                DataOutputStream(bytes).use { output ->
                    repeat(100) { output.writeByte(1); output.writeInt(100_000_000 + it) }
                    output.writeByte(4); output.writeInt(157)
                    output.writeByte(1); output.writeInt(105_900_000)
                }
                socket.getOutputStream().write(bytes.toByteArray())
                await { backend.commands.contains(1 to 105_900_000L) }
                assertTrue(backend.commands.size < 50)
                val gain = backend.commands.indexOf(4 to 157L)
                val final = backend.commands.indexOf(1 to 105_900_000L)
                assertTrue(gain >= 0 && final > gain)
            }
        } finally { engine.stop() }
    }
    @Test fun stopUnblocksAClientThatDoesNotReadIq() {
        val backend = Backend()
        val engine = RtlTcpServerEngine(backend, {}, {}, {})
        engine.start(0)
        val socket = Socket("127.0.0.1", engine.port)
        try {
            header(socket)
            Thread.sleep(100)
            val began = System.nanoTime()
            engine.stop()
            assertTrue("Stop blocked behind network I/O", System.nanoTime()-began < 1_000_000_000)
            assertFalse(backend.alive.get())
            assertEquals(0L, engine.pendingBytes.get())
            assertEquals(1, backend.ended.get())
        } finally { socket.close(); engine.stop() }
    }
}
