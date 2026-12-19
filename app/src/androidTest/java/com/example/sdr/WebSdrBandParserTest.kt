package com.example.sdr

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.sdr.sources.websdr.WebSdrBandParser
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WebSdrBandParserTest {
    @Test fun bandNamesArePlainText() {
        val bands = WebSdrBandParser.parse("""
            var bandinfo = [
                {centerfreq: 221, samplerate: 192, name: '<b>2200M</b>'},
                {centerfreq: 414, samplerate: 192, name: "<span class='band'>LF &amp; MF</span>"},
                {centerfreq: 7100, samplerate: 192, name: '<b>&nbsp;</b>'},
                {centerfreq: 14200, samplerate: 384, name: '20m'},
                {centerfreq: 7100, samplerate: 192, name: '<b>Bob\'s</b> &amp; Co'}
            ];
        """)
        assertEquals(listOf("2200M", "LF & MF", "Band 3", "20m", "Bob's & Co"), bands.map { it.name })
        assertEquals(125_000L, bands.first().lowHz)
        assertEquals(317_000L, bands.first().highHz)
    }
}
