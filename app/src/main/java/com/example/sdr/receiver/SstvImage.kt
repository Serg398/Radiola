package com.example.sdr.receiver

import android.graphics.Bitmap

/** Server images update on the main thread; local decoder images are immutable snapshots. */
internal data class SstvImage(
    val bitmap: Bitmap,
    val mode: String,
    val timestamp: String,
    val lines: Int,
    val revision: Long,
    val withoutVis: Boolean = false,
)
