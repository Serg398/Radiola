package com.example.sdr.sources

import android.text.Html
import okhttp3.HttpUrl
import com.example.sdr.receiver.ReceiverSource

internal fun directoryText(value: String): String =
    if ('<' in value || '&' in value) Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()
    else value.trim()

// A pasted URL can point to the receiver root, a proxy prefix or its HTML page.
internal fun HttpUrl.receiverBase(): HttpUrl {
    val last = pathSegments.last()
    return when {
        last.isEmpty() -> this
        last.endsWith(".html", true) || last.endsWith(".htm", true) -> resolve("./")!!
        else -> newBuilder().addPathSegment("").build()
    }
}

internal fun serverKey(source: ReceiverSource, url: String) = "${source.storedValue}:${url.trimEnd('/')}"

internal data class WebSdrBand(val lowMHz: Double, val highMHz: Double, val antenna: String)
internal data class InternetServer(
    val url: String, val name: String, val location: String,
    val lon: Float, val lat: Float, val users: Int?, val bands: List<WebSdrBand>,
    val source: ReceiverSource = ReceiverSource.WEB_SDR,
    val maxUsers: Int? = null,
) {
    val occupancy = users?.let { if (maxUsers != null) "$it/$maxUsers" else it.toString() }
    val located get() = lat.isFinite() && lon.isFinite()
    val key = serverKey(source, url)
}
internal data class DirectorySnapshot(val receivers: List<InternetServer>, val updatedAt: Long)
