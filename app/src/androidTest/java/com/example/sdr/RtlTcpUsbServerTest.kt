package com.example.sdr

import android.hardware.usb.UsbManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ActivityScenario
import com.example.sdr.sources.rtltcp.UsbServerPhase
import java.io.DataInputStream
import java.net.Socket
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class RtlTcpUsbServerTest {
    @Test fun delayedReaderKeepsCaptureRunningWithBoundedIqQueue() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("usbServerTest") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RadiolaApplication
        val usb = app.getSystemService(UsbManager::class.java)
        val device = usb.deviceList.values.firstOrNull { it.vendorId == 0x0bda && it.productId == 0x2838 }
        assumeTrue(device != null && usb.hasPermission(device))
        val descriptor = checkNotNull(usb.openDevice(device!!))
        try {
            assertEquals(0, NativeSdr.openUsbServer(descriptor.fileDescriptor))
            assertEquals(0, NativeSdr.beginUsbServer())
            // 2.4 Msps produces 3.84 MB in 800 ms; the ring holds only 2 MiB.
            Thread.sleep(800)
            val stalled = NativeSdr.usbServerStats()
            assertEquals(0L, stalled[4])
            assertTrue(stalled[11] > 0)
            assertTrue(stalled[9] in 1..(64L * 32768))
            val received = java.nio.ByteBuffer.allocateDirect(32768)
            repeat(100) { assertTrue(NativeSdr.readUsbServer(received) > 0) }
            assertEquals(0L, NativeSdr.usbServerStats()[4])
        } finally { NativeSdr.closeUsbServer(); descriptor.close() }
    }
    @Test fun foregroundServerStreamsAndReleasesUsbForLocalReceiver() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("usbServerTest") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as RadiolaApplication
        val usb = app.getSystemService(UsbManager::class.java)
        val device = usb.deviceList.values.firstOrNull { it.vendorId == 0x0bda && it.productId == 0x2838 }
        assumeTrue(device != null && usb.hasPermission(device))
        fun waitFor(predicate: () -> Boolean) {
            val deadline = System.nanoTime() + 8_000_000_000
            while (!predicate() && System.nanoTime() < deadline) Thread.sleep(10)
            assertTrue("Server state: ${app.tcpServer.state}", predicate())
        }
        ActivityScenario.launch<MainActivity>(MainActivity::class.java).use {
            try {
                instrumentation.runOnMainSync { app.tcpServer.start(1234) }
                waitFor { app.tcpServer.state.phase == UsbServerPhase.LISTENING }
                assertNotNull(app.tcpServer.serviceOwner)
                Socket("127.0.0.1", 1234).use { socket ->
                    socket.soTimeout = 3000
                    val input = DataInputStream(socket.getInputStream())
                    assertEquals(0x52544c30, input.readInt())
                    assertEquals(6, input.readInt()); assertEquals(29, input.readInt())
                    val iq = ByteArray(32768); input.readFully(iq)
                    assertTrue(iq.distinct().size > 8)
                    waitFor { app.tcpServer.state.phase == UsbServerPhase.CONNECTED }
                    val initial = NativeSdr.usbServerStats()
                    assertEquals(12, initial.size)
                    assertEquals(2_400_000L, initial[5])
                    assertEquals(1L, initial[7])
                    assertEquals(0L, initial[8])
                    socket.getOutputStream().write(java.nio.ByteBuffer.allocate(20)
                        .put(2.toByte()).putInt(2_880_000)
                        .put(3.toByte()).putInt(1)
                        .put(4.toByte()).putInt(157)
                        .put(14.toByte()).putInt(0).array())
                    waitFor {
                        val applied = NativeSdr.usbServerStats()
                        applied[5] == 2_880_000L && applied[6] == 157L && applied[7] == 0L && applied[8] == 0L
                    }
                    val descriptor = checkNotNull(usb.openDevice(device!!))
                    try {
                        assertEquals(-100, NativeSdr.startStream(descriptor.fileDescriptor, 100_500_000))
                    } finally { descriptor.close() }
                }
                waitFor { app.tcpServer.state.phase == UsbServerPhase.LISTENING }
                assertEquals(0L, NativeSdr.usbServerStats()[9])
                instrumentation.runOnMainSync { app.tcpServer.stop() }
                waitFor { app.tcpServer.state.phase == UsbServerPhase.OFF && app.tcpServer.serviceOwner == null }
                val descriptor = checkNotNull(usb.openDevice(device!!))
                try {
                    try {
                        assertEquals(0, NativeSdr.startStream(descriptor.fileDescriptor, 100_500_000))
                        val deadline = System.nanoTime() + 2_000_000_000
                        while (NativeSdr.streamStats()[0] == 0L && System.nanoTime() < deadline) Thread.sleep(5)
                        assertTrue(NativeSdr.streamStats()[0] > 0)
                    } finally { NativeSdr.stopStream() }
                } finally { descriptor.close() }
            } finally {
                instrumentation.runOnMainSync { if (app.tcpServer.active) app.tcpServer.stop() }
            }
        }
    }
}
