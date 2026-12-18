package com.example.sdr.ui.theme

import androidx.core.content.edit
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle

/** Observable palette shared by Compose and native Canvas drawing. */
internal object RadiolaColors {
    enum class Theme(val label: String) {
        LIGHT("Standard"), DARK("Amber"), MONOCHROME("Monochrome"), OLED("OLED"), NEON_OLED("Neon OLED");

        companion object {
            fun fromStored(value: String?, legacyDark: Boolean?): Theme =
                entries.firstOrNull { it.name == value } ?: when {
                    value == null && legacyDark == null -> DARK
                    value != "RETRO" && legacyDark == true -> DARK
                    else -> LIGHT
                }
        }
    }
    var selected by mutableStateOf(Theme.DARK)
        private set
    val dark get() = selected != Theme.LIGHT
    private val oled get() = selected == Theme.OLED || selected == Theme.NEON_OLED
    fun select(theme: Theme, context: android.content.Context) {
        selected = theme
        context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)
            .edit { putString("theme", theme.name) }
    }
    fun adaptive(light: Color, night: Color) = when (selected) {
        Theme.LIGHT -> light
        Theme.DARK -> night
        Theme.MONOCHROME -> {
            val gray = night.red * .2126f + night.green * .7152f + night.blue * .0722f
            Color(gray, gray, gray, night.alpha)
        }
        Theme.OLED -> {
            val gray = night.red * .2126f + night.green * .7152f + night.blue * .0722f
            val level = if (gray < .14f) 0f else gray
            Color(level, level, level, night.alpha)
        }
        Theme.NEON_OLED -> {
            val brightness = night.red * .2126f + night.green * .7152f + night.blue * .0722f
            val chroma = maxOf(night.red, night.green, night.blue) - minOf(night.red, night.green, night.blue)
            when {
                brightness < .14f -> Color.Black.copy(alpha = night.alpha)
                chroma > .12f -> Color(.15f * brightness, .62f * brightness, brightness, night.alpha)
                else -> Color(brightness * .85f, brightness * .94f, brightness, night.alpha)
            }
        }
    }
    val background get() = adaptive(Color(0xFFF1F3F6), Color(0xFF101214))
    val surface get() = if (oled) Color.Black else adaptive(Color(0xFFFFFFFF), Color(0xFF1A1D20))
    val sidebar get() = adaptive(Color(0xFFE8ECF1), Color(0xFF16191C))
    val border get() = adaptive(Color(0xFFCAD2DD), Color(0xFF3C4248))
    val primary get() = when (selected) {
        Theme.NEON_OLED -> Color(0xFF409CFF)
        Theme.OLED -> Color(0xFFD8D8D8)
        else -> adaptive(Color(0xFF205BCB), Color(0xFFE8B36A))
    }
    val receiveChannel get() = if (dark) Color(0xFFEF6666) else Color(0xFFC63737)
    val primaryTint get() = when (selected) {
        Theme.NEON_OLED -> Color(0xFF071A30)
        Theme.OLED -> Color(0xFF202020)
        else -> adaptive(Color(0xFFE3ECFC), Color(0xFF393025))
    }
    val text get() = adaptive(Color(0xFF202B3B), Color(0xFFECEEF0))
    val secondaryText get() = adaptive(Color(0xFF53647A), Color(0xFFACB3BC))
    val plot get() = adaptive(Color(0xFFFAFBFD), Color(0xFF111416))
    val plotGrid get() = adaptive(Color(0xFFE2E7EE), Color(0xFF292F34))
    val success get() = adaptive(Color(0xFF147450), Color(0xFF77C7A2))
    val warning get() = adaptive(Color(0xFFAC4D14), Color(0xFFF2A269))
    val onPrimary get() = if (dark) surface else Color.White
    val activeMode get() = if (dark) primaryTint else primary
    val onActiveMode get() = if (dark) primary else Color.White
}

@Composable
internal fun RadiolaTheme(interfaceScalePercent: Int?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    remember(context.applicationContext) {
        val preferences = context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)
        val saved = preferences.getString("theme", null)
        val legacyDark = if (preferences.contains("dark")) preferences.getBoolean("dark", false) else null
        val theme = RadiolaColors.Theme.fromStored(saved, legacyDark)
        RadiolaColors.select(theme, context)
        true
    }
    val scheme = if (RadiolaColors.dark) darkColorScheme(
        primary = RadiolaColors.primary, onPrimary = RadiolaColors.onPrimary,
        background = RadiolaColors.background, onBackground = RadiolaColors.text,
        surface = RadiolaColors.surface, onSurface = RadiolaColors.text,
        primaryContainer = RadiolaColors.primaryTint, onPrimaryContainer = RadiolaColors.primary,
        surfaceVariant = RadiolaColors.sidebar, onSurfaceVariant = RadiolaColors.secondaryText,
        outline = RadiolaColors.border,
    ) else lightColorScheme(
        primary = RadiolaColors.primary, onPrimary = RadiolaColors.onPrimary,
        background = RadiolaColors.background, onBackground = RadiolaColors.text,
        surface = RadiolaColors.surface, onSurface = RadiolaColors.text,
        primaryContainer = RadiolaColors.primaryTint, onPrimaryContainer = RadiolaColors.primary,
        surfaceVariant = RadiolaColors.sidebar, onSurfaceVariant = RadiolaColors.secondaryText,
        outline = RadiolaColors.border,
    )
    ReceiverScale(interfaceScalePercent) {
        MaterialTheme(colorScheme = scheme) {
            // Keep the existing text metrics: changing colors must not alter layout.
            CompositionLocalProvider(LocalTextStyle provides TextStyle.Default, content = content)
        }
    }
}
