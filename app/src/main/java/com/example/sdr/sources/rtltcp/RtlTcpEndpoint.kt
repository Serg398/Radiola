package com.example.sdr.sources.rtltcp

data class RtlTcpEndpoint(val host: String, val port: Int = 1234) {
    init {
        require(host.isNotBlank() && host.length <= 253 && host.none { it.isWhitespace() || it in "/\\?#@" }) { "Invalid RTL-TCP host" }
        require(port in 1..65535) { "Invalid RTL-TCP port" }
    }
    val authority get() = if (':' in host) "[$host]:$port" else "$host:$port"
    val key get() = "rtl-tcp://$authority"
    companion object {
        fun fromKey(value: String): RtlTcpEndpoint {
            val uri = java.net.URI(value)
            require(uri.scheme == "rtl-tcp" && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.path.isNullOrEmpty()) { "Invalid RTL-TCP address" }
            return RtlTcpEndpoint(requireNotNull(uri.host).removeSurrounding("[", "]"), if (uri.port == -1) 1234 else uri.port)
        }
    }
}
