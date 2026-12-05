package com.example.sdr

import com.example.sdr.sources.rtltcp.RtlTcpEndpoint
import com.example.sdr.sources.rtltcp.RtlTcpHeader
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class RtlTcpProtocolTest {
    @Test fun parsesNetworkOrderHeaderAndRejectsMalformedData() {
        val bytes = ByteBuffer.allocate(12).put(byteArrayOf(82,84,76,48)).putInt(6).putInt(29).array()
        assertEquals(RtlTcpHeader(6,29), RtlTcpHeader.parse(bytes))
        for (invalid in listOf(bytes.copyOf(11), bytes.copyOf().apply { this[0] = 0 },
            ByteBuffer.wrap(bytes.copyOf()).putInt(8, -1).array())) {
            assertThrows(IllegalArgumentException::class.java) { RtlTcpHeader.parse(invalid) }
        }
    }
    @Test fun validatesEndpointsAndRoundTripsIpv6Favorites() {
        for (endpoint in listOf(RtlTcpEndpoint("192.168.1.132"), RtlTcpEndpoint("sdr.local", 1235), RtlTcpEndpoint("::1"))) {
            assertEquals(endpoint, RtlTcpEndpoint.fromKey(endpoint.key))
        }
        for (host in listOf("", "a b", "http://server", "a/b", "user@host")) {
            assertThrows(IllegalArgumentException::class.java) { RtlTcpEndpoint(host) }
        }
        assertThrows(IllegalArgumentException::class.java) { RtlTcpEndpoint("host", 0) }
        assertThrows(IllegalArgumentException::class.java) { RtlTcpEndpoint.fromKey("http://host:1234") }
    }
}
