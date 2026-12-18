package com.example.sdr.platform

/** Time constants for the displayed spectrum, independent of the source frame rate. */
internal enum class SpectrumSmoothing(val riseSeconds: Double, val fallSeconds: Double) {
    DISABLED(0.0, 0.0),
    LOW(0.025, 0.050),
    MEDIUM(0.060, 0.120),
    HIGH(0.150, 0.300);

    companion object {
        fun fromStored(value: String?): SpectrumSmoothing =
            entries.firstOrNull { it.name == value } ?: MEDIUM
    }
}
