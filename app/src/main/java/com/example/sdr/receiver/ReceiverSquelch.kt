package com.example.sdr.receiver

/** Threshold uses the same relative dBFS scale as the S-meter. */
data class ReceiverSquelch(val enabled: Boolean = false, val thresholdDbfs: Float = -65f) {
    companion object {
        const val MIN_THRESHOLD = -90f
        const val MAX_THRESHOLD = 34f // S9 +70 on the relative S-meter scale.
    }
}
