package com.example.sdr.platform

enum class WaterfallTheme(val label: String) {
    AUTO("Auto"), CLASSIC("Classic"), AMBER("Amber");

    fun usesWarmPalette(darkInterface: Boolean): Boolean = when (this) {
        AUTO -> darkInterface
        CLASSIC -> false
        AMBER -> true
    }

    companion object {
        fun fromStored(value: String?): WaterfallTheme = entries.firstOrNull { it.name == value } ?: AUTO
    }
}
