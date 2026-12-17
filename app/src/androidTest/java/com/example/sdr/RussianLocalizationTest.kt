package com.example.sdr

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import com.example.sdr.ui.localization.receiverMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Resource checks only: do not open screens or change the phone's language. */
class RussianLocalizationTest {
    private fun context(language: String) = InstrumentationRegistry.getInstrumentation().targetContext.let { base ->
        base.createConfigurationContext(Configuration(base.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
        })
    }

    @Test fun russianAndEnglishResourcesFormatCountsAndValues() {
        val ru = context("ru")
        val en = context("en")
        assertEquals("Настройки", ru.getString(R.string.ui_settings))
        assertEquals("Settings", en.getString(R.string.ui_settings))
        assertTrue(en.getString(R.string.app_name).startsWith("Радиола"))
        assertEquals("RECONNECTING…", en.getString(R.string.ui_reconnecting))
        assertEquals("Строк: 12 / 40", ru.getString(R.string.ui_image_lines, 12, 40))
        assertEquals("Lines: 12 / 40", en.getString(R.string.ui_image_lines, 12, 40))
        assertEquals("Заряд батареи: 75%", ru.getString(R.string.ui_battery_percent, 75))
        assertEquals("Battery: 75%", en.getString(R.string.ui_battery_percent, 75))
        assertEquals("Полоса WFM", ru.getString(R.string.ui_mode_bandwidth, "WFM"))
    }

    @Test fun applicationErrorsAreLocalizedWithoutTranslatingRemoteContent() {
        val ru = context("ru")
        assertEquals("Аудиопоток остановился; переподключение", ru.receiverMessage("Audio stream stalled; reconnecting"))
        assertEquals("Ошибка настройки частоты: -5", ru.receiverMessage("Tune failed: -5"))
        val incomplete = "Receiver failed: RTL-TCP server disconnected before sending the full header"
        assertEquals("Сервер RTL-TCP отключился до завершения передачи заголовка; повторная попытка",
            ru.receiverMessage("$incomplete; retrying"))
        assertEquals("RTL-TCP server disconnected before sending the full header", context("en").receiverMessage(incomplete))
        val serverNotice = "Server: Receiver in New York / CQ TEST DE K1ABC"
        assertEquals("Сервер: Receiver in New York / CQ TEST DE K1ABC", ru.receiverMessage(serverNotice))
        assertEquals("CQ TEST DE K1ABC", ru.receiverMessage("CQ TEST DE K1ABC"))
        assertTrue(ru.receiverMessage("Enter a positive frequency in MHz").contains("МГц"))
    }
}
