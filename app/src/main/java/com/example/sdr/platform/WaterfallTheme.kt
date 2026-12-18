package com.example.sdr.platform

enum class WaterfallTheme(val label: String) {
    AUTO("Auto"), CLASSIC("Classic"), AMBER("Amber"), MONOCHROME("Monochrome"), NEON("Neon blue");

    fun resolved(darkInterface: Boolean, monochromeInterface: Boolean, neonInterface: Boolean = false): WaterfallTheme =
        if (this != AUTO) this else if (neonInterface) NEON else if (monochromeInterface) MONOCHROME else if (darkInterface) AMBER else CLASSIC

    companion object {
        fun fromStored(value: String?, hasPreviousTheme: Boolean = false): WaterfallTheme =
            entries.firstOrNull { it.name == value } ?: if (value == null && !hasPreviousTheme) CLASSIC else AUTO
    }
}
