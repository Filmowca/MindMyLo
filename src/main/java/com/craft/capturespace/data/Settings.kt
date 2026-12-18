package com.craft.capturespace.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec


class Settings(ctx: Context) {
    val prefs: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun str(k: String, d: String) = prefs.getString(k, d) ?: d
    private fun put(k: String, v: String) = prefs.edit().putString(k, v).apply()
    private fun bool(k: String, d: Boolean) = prefs.getBoolean(k, d)
    private fun put(k: String, v: Boolean) = prefs.edit().putBoolean(k, v).apply()

    /** Download on-device models only over Wi-Fi (default on). */
    var modelsWifiOnly: Boolean
        get() = bool("models_wifi_only", true)
        set(v) = put("models_wifi_only", v)
    var autoAnalyze: Boolean
        get() = bool("auto_analyze", true)
        set(v) = put("auto_analyze", v)
    /** App UI language tag: "system", "pl", "en", "de", "es", "fr" or "uk". */
    var appLanguage: String
        get() = str("app_language", "system")
        set(v) = put("app_language", v)
    /** Whisper transcription language: "app" (match app language, default), "auto", or explicit code ("pl", "en", "de", "es", "fr", "uk"). */
    var speechLanguage: String
        get() = str("speech_language", "app")
        set(v) = put("speech_language", v)
    /** Active on-device AI performance profile: "light" (default), "balanced" or "max". */
    var modelProfile: String
        get() = str("model_profile", "light")
        set(v) = put("model_profile", v)
    /** Current transcription language setting (kept for compatibility). */
    val language: String get() = speechLanguage
    /** Android 12+ Material You dynamic colors, enabled by default. */
    var dynamicColors: Boolean
        get() = bool("dynamic_colors", true)
        set(v) = put("dynamic_colors", v)

    /**
     * Link previews: "ask" (not decided yet: asked on the first shared link), "on" or "off".
     * When on, only the shared public page itself is read (title, description, preview picture).
     */
    var linkPreviews: String
        get() = str("link_previews", "ask")
        set(v) = put("link_previews", v)

    /** 0 = follow the phone, 1 = light, 2 = dark */
    var theme: Int
        get() = prefs.getInt("theme", 0)
        set(v) = prefs.edit().putInt("theme", v).apply()
    var showFilters: Boolean
        get() = bool("filters", true)
        set(v) = put("filters", v)
    var haptics: Boolean
        get() = bool("haptics", true)
        set(v) = put("haptics", v)
    var onboarded: Boolean
        get() = bool("onboarded", false)
        set(v) = put("onboarded", v)

    // Shortcuts that stand in for the Essential Key.
    var volumeShortcut: Boolean
        get() = bool("volume_shortcut", true)
        set(v) = put("volume_shortcut", v)
    /** "screenshot" or "open" */
    var doublePressAction: String
        get() = str("double_action", "screenshot")
        set(v) = put("double_action", v)
    /** "voice" or "none" */
    var holdAction: String
        get() = str("hold_action", "voice")
        set(v) = put("hold_action", v)
    var floatingButton: Boolean
        get() = bool("floating", false)
        set(v) = put("floating", v)
    /** Samsung-style swipe-from-edge overlay panel using SYSTEM_ALERT_WINDOW. */
    var edgePanel: Boolean
        get() = bool("edge_panel", false)
        set(v) = put("edge_panel", v)
    /** Screen edge for the swipe handle: "right" (default) or "left". */
    var edgeSide: String
        get() = str("edge_side", "right")
        set(v) = put("edge_side", v)
    /** Vertical handle position along screen height (10..90%, default 45%). */
    var edgePositionPercent: Int
        get() = prefs.getInt("edge_pos_pct", 45).coerceIn(10, 90)
        set(v) = prefs.edit().putInt("edge_pos_pct", v.coerceIn(10, 90)).apply()
    /** Handle transparency percentage (0..80%, default 35% transparent = 65% opacity). */
    var edgeTransparency: Int
        get() = prefs.getInt("edge_transparency", 35).coerceIn(0, 80)
        set(v) = prefs.edit().putInt("edge_transparency", v.coerceIn(0, 80)).apply()
    /** Ordered comma-separated list of enabled Radial Edge Pie actions ("voice", "screen", "note", "camera"). */
    var edgeActionsRaw: String
        get() = str("edge_pie_actions", DEFAULT_EDGE_ACTIONS)
        set(v) = put("edge_pie_actions", v)
    /** Complete ordered list of all 4 edge actions (preserving user custom order even when some are unchecked). */
    var edgeActionsOrderRaw: String
        get() = str("edge_pie_order", DEFAULT_EDGE_ACTIONS)
        set(v) = put("edge_pie_order", v)

    fun enabledEdgeActions(): List<String> {
        val valid = ALL_EDGE_ACTIONS.toSet()
        val parsed = edgeActionsRaw.split(',').map { it.trim() }.filter { it in valid }.distinct()
        return parsed.ifEmpty { listOf("voice") }
    }

    fun orderedAllEdgeActions(): List<String> {
        val valid = ALL_EDGE_ACTIONS
        val ordered = edgeActionsOrderRaw.split(',').map { it.trim() }.filter { it in valid }.distinct().toMutableList()
        for (a in valid) if (a !in ordered) ordered.add(a)
        return ordered
    }

    fun saveEdgeActionsConfig(order: List<String>, enabledSet: Set<String>) {
        val cleanOrder = order.filter { it in ALL_EDGE_ACTIONS }.distinct().toMutableList()
        for (a in ALL_EDGE_ACTIONS) if (a !in cleanOrder) cleanOrder.add(a)
        val cleanEnabled = cleanOrder.filter { it in enabledSet }.ifEmpty { listOf(cleanOrder.first()) }
        prefs.edit()
            .putString("edge_pie_order", cleanOrder.joinToString(","))
            .putString("edge_pie_actions", cleanEnabled.joinToString(","))
            .apply()
    }

    /** Show banner prompt asking to add AI-detected tasks/events to system Calendar (default true). */
    var calendarPrompt: Boolean
        get() = bool("calendar_prompt", true)
        set(v) = put("calendar_prompt", v)

    fun isCalendarPromptDismissed(itemId: Long): Boolean {
        val raw = str("cal_prompt_dismissed", "")
        if (raw.isBlank()) return false
        return raw.split(',').any { it == itemId.toString() }
    }

    fun dismissCalendarPrompt(itemId: Long) {
        val existing = str("cal_prompt_dismissed", "")
            .split(',')
            .filter { it.isNotBlank() }
            .toMutableList()
        val token = itemId.toString()
        existing.remove(token)
        existing.add(token)
        val trimmed = if (existing.size > 200) existing.takeLast(200) else existing
        put("cal_prompt_dismissed", trimmed.joinToString(","))
    }

    /** Optional silent check for MindMylo updates on GitHub every 7 days (default true). */
    var autoUpdateCheck: Boolean
        get() = bool("auto_update_check", true)
        set(v) = put("auto_update_check", v)
    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(v) = prefs.edit().putLong("last_update_check_ms", v).apply()
    var cachedUpdateUrl: String
        get() = str("cached_update_url", "")
        set(v) = put("cached_update_url", v)
    var cachedUpdateLabel: String
        get() = str("cached_update_label", "")
        set(v) = put("cached_update_label", v)
    var dismissedUpdateLabel: String
        get() = str("dismissed_update_label", "")
        set(v) = put("dismissed_update_label", v)

    /** Quarterly (90-day) local WorkManager reminder to export a .zip backup (default true). */
    var quarterlyBackupReminder: Boolean
        get() = bool("backup_reminder_90d", true)
        set(v) = put("backup_reminder_90d", v)
    var lastBackupExportMs: Long
        get() = prefs.getLong("last_backup_export_ms", 0L)
        set(v) = prefs.edit().putLong("last_backup_export_ms", v).apply()
    var firstLaunchMs: Long
        get() = prefs.getLong("first_launch_ms", 0L)
        set(v) = prefs.edit().putLong("first_launch_ms", v).apply()
    var lastBackupReminderNotifiedMs: Long
        get() = prefs.getLong("last_backup_notified_ms", 0L)
        set(v) = prefs.edit().putLong("last_backup_notified_ms", v).apply()

    fun ensureFirstLaunchTimestamp(): Long {
        var ts = firstLaunchMs
        if (ts <= 0L) {
            ts = System.currentTimeMillis()
            firstLaunchMs = ts
        }
        return ts
    }

    fun backupBaselineTimestamp(): Long {
        val exported = lastBackupExportMs
        return if (exported > 0L) exported else ensureFirstLaunchTimestamp()
    }
    var notificationShortcut: Boolean
        get() = bool("notification_shortcut", false)
        set(v) = put("notification_shortcut", v)
    /** What the power-button assistant opens: "menu", "screenshot", "voice" or "note". */
    var assistAction: String
        get() = str("assist_action", "menu")
        set(v) = put("assist_action", v)

    var reminders: Boolean
        get() = bool("reminders", true)
        set(v) = put("reminders", v)
    var reminderLeadMinutes: Int
        get() = prefs.getInt("lead", 10)
        set(v) = prefs.edit().putInt("lead", v).apply()

    /**
     * The app uses no AI key of any kind. Earlier versions stored a Gemini key here; this erases
     * it, its Android Keystore key and the old model settings from the phone.
     */
    fun forgetOldAiKey() {
        if (prefs.contains("ai_key") || prefs.contains("model") || prefs.contains("api_base")) {
            prefs.edit().remove("ai_key").remove("model").remove("embed_model").remove("api_base").apply()
        }
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias("capture_space_ai_key")) ks.deleteEntry("capture_space_ai_key")
        } catch (_: Exception) {
        }
    }

    companion object {
        val ALL_EDGE_ACTIONS = listOf("voice", "screen", "note", "camera")
        const val DEFAULT_EDGE_ACTIONS = "voice,screen,note,camera"
    }
}
