package com.example.sdr.sources.rtltcp

// Fallback for hotspot interfaces not exposed as ConnectivityManager networks.
// Generic bridges, Ethernet, USB tethering, cellular and VPN are not eligible.
private val wifiInterface = Regex("^(wlan|swlan|softap|ap[0-9]|ap_br_wlan|br[-_]wlan).*", RegexOption.IGNORE_CASE)
internal fun isServerWifiInterface(name: String) = wifiInterface.matches(name)
