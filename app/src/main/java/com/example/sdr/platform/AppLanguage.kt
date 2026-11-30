package com.example.sdr.platform

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

enum class AppLanguage(val tag: String, val label: String) {
    SYSTEM("", "System default"), RUSSIAN("ru", "Русский"), ENGLISH("en", "English");

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull {
            it.tag == tag.orEmpty().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        } ?: SYSTEM
    }
}

/** Native app locales on Android 13+, a scoped configuration context on older devices. */
object AppLanguages {
    private const val PREFERENCES = "app_language"

    fun current(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            return AppLanguage.fromTag(if (locales.isEmpty) null else locales[0].language)
        }
        return AppLanguage.fromTag(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString("tag", null))
    }

    fun wrap(context: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return context
        val language = current(context)
        if (language == AppLanguage.SYSTEM || context.resources.configuration.locales[0].language == language.tag) return context
        val configuration = Configuration(context.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags(language.tag))
        }
        return context.createConfigurationContext(configuration)
    }

    fun select(activity: Activity, language: AppLanguage) {
        if (current(activity) == language) return
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag)
        } else {
            activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit { putString("tag", language.tag) }
            activity.recreate()
        }
    }
}
