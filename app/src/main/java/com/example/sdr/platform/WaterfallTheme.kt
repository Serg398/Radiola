package com.example.sdr.platform

enum class WaterfallTheme(val label: String) {
    AUTO("Auto"), CLASSIC("Classic"), AMBER("Amber"), MONOCHROME("Monochrome");

    fun resolved(darkInterface: Boolean, monochromeInterface: Boolean): WaterfallTheme =
        if (this != AUTO) this else if (monochromeInterface) MONOCHROME else if (darkInterface) AMBER else CLASSIC

    companion object {
        fun fromStored(value: String?): WaterfallTheme = entries.firstOrNull { it.name == value } ?: AUTO
    }
}
