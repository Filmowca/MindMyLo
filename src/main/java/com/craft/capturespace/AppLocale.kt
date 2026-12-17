package com.craft.capturespace

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * Per-app language helper backed by AndroidX [AppCompatDelegate.setApplicationLocales].
 * Supports system default plus Polish, English, German, Spanish, French and Ukrainian.
 */
object AppLocale {
    val SUPPORTED = listOf("pl", "en", "de", "es", "fr", "uk")

    /** Returns "system" when following OS language, or one of [SUPPORTED]. */
    fun selectedTag(): String {
        val locales = runCatching { AppCompatDelegate.getApplicationLocales() }.getOrNull()
        if (locales != null && !locales.isEmpty && locales[0] != null) {
            return normaliseCode(locales[0]!!.language)
        }
        if (!App.isReady()) return "system"
        return App.instance.settings.appLanguage.takeIf { it in SUPPORTED } ?: "system"
    }

    /** Immediately switches the UI language across the app via AndroidX Per-App Language. */
    fun apply(tag: String) {
        val clean = if (tag in SUPPORTED) tag else "system"
        if (App.isReady()) App.instance.settings.appLanguage = clean
        val target = if (clean == "system") {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(clean)
        }
        if (AppCompatDelegate.getApplicationLocales() != target) {
            AppCompatDelegate.setApplicationLocales(target)
        }
        if (App.isReady()) {
            val ctx = App.instance
            com.craft.capturespace.data.Notifications.createChannels(ctx)
            if (ctx.settings.notificationShortcut) com.craft.capturespace.data.Notifications.showShortcut(ctx)
        }
    }

    /** Syncs stored preference to AppCompatDelegate on startup if needed. */
    fun syncOnStartup() {
        if (!App.isReady()) return
        val current = AppCompatDelegate.getApplicationLocales()
        val saved = App.instance.settings.appLanguage
        if (current.isEmpty && saved in SUPPORTED) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(saved))
        } else if (!current.isEmpty && current[0] != null) {
            val tag = normaliseCode(current[0]!!.language)
            if (tag in SUPPORTED && saved != tag) {
                App.instance.settings.appLanguage = tag
            }
        }
    }

    /** Effective [Locale] currently active for UI, date formatting and AI prompts. */
    fun activeLocale(): Locale {
        val locales = runCatching { AppCompatDelegate.getApplicationLocales() }.getOrNull()
        if (locales != null && !locales.isEmpty && locales[0] != null) return locales[0]!!
        if (App.isReady()) {
            val saved = App.instance.settings.appLanguage
            if (saved in SUPPORTED) return Locale.forLanguageTag(saved)
        }
        return Locale.getDefault()
    }

    /** Effective language code among [SUPPORTED], defaulting to "en" if OS is in another language. */
    fun activeCode(): String {
        val code = normaliseCode(activeLocale().language)
        return if (code in SUPPORTED) code else "en"
    }

    /** Resolves Whisper speech recognition language code ("auto" or a specific language code). */
    fun resolveWhisperLanguage(): String {
        if (!App.isReady()) return activeCode()
        return when (val pref = App.instance.settings.speechLanguage) {
            "app", "" -> activeCode()
            "auto" -> "auto"
            else -> normaliseCode(pref).takeIf { it in SUPPORTED } ?: activeCode()
        }
    }

    /** Wraps [base] with the active [Locale] so services, notifications and background workers get localized strings. */
    fun context(base: Context = App.instance): Context {
        val loc = activeLocale()
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        return base.createConfigurationContext(cfg)
    }

    fun string(base: Context = App.instance, @StringRes resId: Int, vararg args: Any): String {
        val c = context(base)
        return if (args.isEmpty()) c.getString(resId) else c.getString(resId, *args)
    }

    fun stringOrFallback(@StringRes resId: Int, fallback: String, vararg args: Any): String {
        if (!App.isReady()) return fallback
        return runCatching { string(App.instance, resId, *args) }.getOrDefault(fallback)
    }

    private fun normaliseCode(raw: String): String = when (val c = raw.trim().lowercase(Locale.ROOT)) {
        "ua" -> "uk"
        else -> c
    }
}
