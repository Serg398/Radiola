package com.example.sdr.receiver

enum class TuningStep(val label: String, val fixedHz: Long?) {
    AUTO("AUTO", null),
    KHZ_0_1("0,1 kHz", 100L),
    KHZ_0_5("0,5 kHz", 500L),
    KHZ_1("1 kHz", 1_000L),
    KHZ_5("5 kHz", 5_000L),
    KHZ_9("9 kHz", 9_000L),
    KHZ_10("10 kHz", 10_000L),
    KHZ_12_5("12,5 kHz", 12_500L),
    KHZ_25("25 kHz", 25_000L),
    KHZ_50("50 kHz", 50_000L),
    KHZ_100("100 kHz", 100_000L),
    KHZ_500("500 kHz", 500_000L),
    MHZ_1("1 MHz", 1_000_000L);

    val gridHz: Long get() = fixedHz ?: 1_000L

    fun nearestHz(hz: Long): Long = (hz + gridHz / 2) / gridHz * gridHz

    // A partial turn from an off-grid frequency counts as the first detent.
    fun encoderTargetHz(hz: Long, delta: Long): Long {
        val remainder = hz % gridHz
        if (remainder == 0L || delta == 0L) return hz + delta
        return hz + delta - remainder + if (delta < 0) gridHz else 0L
    }

    // Speeds in dp/s give the same feel on displays with different pixel densities.
    // Different up/down thresholds prevent step chatter near a speed boundary.
    fun hzForSpeed(dpPerSecond: Float, previousHz: Long = 1_000L): Long = fixedHz ?: when {
        dpPerSecond >= 4200f -> 50_000L
        previousHz == 50_000L && dpPerSecond >= 350f -> 50_000L
        dpPerSecond >= 3200f -> 25_000L
        previousHz >= 25_000L && dpPerSecond >= 250f -> 25_000L
        dpPerSecond >= 1200f -> 10_000L
        previousHz >= 10_000L && dpPerSecond >= 150f -> 10_000L
        else -> 1_000L
    }

    fun shortLabel(hz: Long): String = when {
        hz == 100L -> "0,1k"
        hz == 500L -> "0,5k"
        hz == 12_500L -> "12,5k"
        hz >= 1_000_000L -> "${hz / 1_000_000}M"
        else -> "${hz / 1000}k"
    }

    companion object {
        fun fromStored(value: String?): TuningStep = entries.firstOrNull { it.name == value } ?: KHZ_1
    }
}
