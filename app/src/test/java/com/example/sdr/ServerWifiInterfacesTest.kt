package com.example.sdr

import com.example.sdr.sources.rtltcp.isServerWifiInterface
import org.junit.Assert.*
import org.junit.Test

class ServerWifiInterfacesTest {
    @Test fun acceptsWirelessAndHotspotInterfaces() {
        listOf("wlan0", "wlan1", "swlan0", "ap0", "softap0", "ap_br_wlan0", "br-wlan0").forEach {
            assertTrue(it, isServerWifiInterface(it))
        }
    }
    @Test fun rejectsWiredCellularVpnAndWifiDirectInterfaces() {
        listOf("eth0", "usb0", "rndis0", "br0", "rmnet_data0", "tun0", "ppp0", "p2p0", "lo").forEach {
            assertFalse(it, isServerWifiInterface(it))
        }
    }
}
