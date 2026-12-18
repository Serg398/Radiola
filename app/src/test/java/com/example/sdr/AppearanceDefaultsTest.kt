package com.example.sdr

import com.example.sdr.platform.WaterfallTheme
import com.example.sdr.ui.theme.RadiolaColors.Theme
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceDefaultsTest {
    @Test fun firstLaunchUsesAmberWithClassicWaterfall() {
        assertEquals(Theme.DARK, Theme.fromStored(null, null))
        val palette = WaterfallTheme.fromStored(null)
        assertEquals(WaterfallTheme.CLASSIC, palette)
        assertEquals(WaterfallTheme.CLASSIC, palette.resolved(darkInterface = true, monochromeInterface = false))
    }

    @Test fun explicitSelectionsSurviveUpdates() {
        for (theme in Theme.entries) assertEquals(theme, Theme.fromStored(theme.name, null))
        for (palette in WaterfallTheme.entries) {
            assertEquals(palette, WaterfallTheme.fromStored(palette.name, hasPreviousTheme = true))
        }
    }

    @Test fun legacyThemeAndImplicitAutoArePreserved() {
        assertEquals(Theme.LIGHT, Theme.fromStored(null, false))
        assertEquals(Theme.DARK, Theme.fromStored(null, true))
        assertEquals(Theme.LIGHT, Theme.fromStored("RETRO", true))
        assertEquals(WaterfallTheme.AUTO, WaterfallTheme.fromStored(null, hasPreviousTheme = true))
    }
}
