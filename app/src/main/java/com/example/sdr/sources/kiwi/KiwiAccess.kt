package com.example.sdr.sources.kiwi

import okhttp3.HttpUrl
import java.net.URLEncoder

/** Credentials are scoped to a receiver root, including its reverse-proxy path. */
internal class KiwiAccess(private val root: String, val callsign: String, val password: String) {
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun auth(endpoint: HttpUrl): String? {
        if (password.isEmpty()) return "SET auth t=kiwi p="
        if (!matches(endpoint)) return null
        return "SET auth t=prot p=${encode(password)}"
    }

    fun identity(endpoint: HttpUrl): String {
        val name = if (callsign.isNotEmpty() && matches(endpoint)) callsign else "Radiola"
        return "SET ident_user=${encode(name)}"
    }

    private fun matches(endpoint: HttpUrl): Boolean {
        val prefix = root + "ws/kiwi/"
        val url = endpoint.toString()
        if (!url.startsWith(prefix)) return false
        val path = url.substring(prefix.length)
        val id = path.substringBefore('/')
        val channel = path.substringAfter('/')
        return id.isNotEmpty() && id.all { it in '0'..'9' } && (channel == "SND" || channel == "W/F")
    }
}
