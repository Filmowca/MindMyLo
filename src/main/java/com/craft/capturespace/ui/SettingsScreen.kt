package com.craft.capturespace.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.Build
import android.provider.Settings as SysSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.LocalAi
import com.craft.capturespace.ai.Models
import com.craft.capturespace.capture.CaptureActivity
import com.craft.capturespace.data.BackupManager
import com.craft.capturespace.data.InvalidBackupException
import com.craft.capturespace.data.Notifications
import com.craft.capturespace.data.Reminders
import com.craft.capturespace.shortcuts.CaptureTile
import com.craft.capturespace.shortcuts.Haptics
import com.craft.capturespace.shortcuts.KeyService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val URL_SUPPI_PL = "https://suppi.pl/filmowca"
private const val URL_KOFI_GLOBAL = "https://ko-fi.com/filmowca"

@Composable
fun SettingsScreen(
    nav: Nav,
    onTheme: (Int) -> Unit,
    onDynamicColors: (Boolean) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val s = App.instance.settings
    val scope = rememberCoroutineScope()

    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    val serviceOn = remember(tick) { keyServiceEnabled(ctx) }
    val assistantOn = remember(tick) { isDefaultAssistant(ctx) }

    var appLang by remember(tick) { mutableStateOf(AppLocale.selectedTag()) }
    var linkPreviews by remember { mutableStateOf(s.linkPreviews == "on") }
    var auto by remember { mutableStateOf(s.autoAnalyze) }
    var speechLang by remember { mutableStateOf(s.speechLanguage) }
    var theme by remember { mutableIntStateOf(s.theme) }
    var dynamicCol by remember { mutableStateOf(s.dynamicColors) }
    var filters by remember { mutableStateOf(s.showFilters) }
    var haptics by remember { mutableStateOf(s.haptics) }
    var volume by remember { mutableStateOf(s.volumeShortcut) }
    var dbl by remember { mutableStateOf(s.doublePressAction) }
    var hold by remember { mutableStateOf(s.holdAction) }
    var floating by remember { mutableStateOf(s.floatingButton) }
    var disclose by remember { mutableStateOf(false) }
    var notif by remember { mutableStateOf(s.notificationShortcut) }
    var assist by remember { mutableStateOf(s.assistAction) }
    var reminders by remember { mutableStateOf(s.reminders) }
    var lead by remember { mutableIntStateOf(s.reminderLeadMinutes) }

    // Backup & Restore state
    var backupBusy by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupIsError by remember { mutableStateOf(false) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            backupIsError = false
            backupStatus = AppLocale.string(ctx, R.string.backup_exporting)
            scope.launch(Dispatchers.IO) {
                try {
                    val count = BackupManager.exportZip(ctx, uri)
                    val okMsg = AppLocale.string(ctx, R.string.backup_export_ok, count)
                    withContext(Dispatchers.Main) {
                        backupBusy = false
                        backupIsError = false
                        backupStatus = okMsg
                        Toast.makeText(ctx, okMsg, Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    val errMsg = AppLocale.string(ctx, R.string.backup_export_fail, e.message ?: e.javaClass.simpleName)
                    withContext(Dispatchers.Main) {
                        backupBusy = false
                        backupIsError = true
                        backupStatus = errMsg
                        Toast.makeText(ctx, errMsg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    Column(Modifier.fillMaxSize().background(cs.background)) {
        TopBar(stringResource(R.string.settings_title), nav)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // ---------------- 1. Voluntary Support Tiles (very top of Settings) ----------------
            Group(stringResource(R.string.settings_support_section)) {
                Text(
                    stringResource(R.string.settings_support_desc),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                SupportTile(
                    badge = "PL",
                    title = stringResource(R.string.support_pl_title),
                    subtitle = stringResource(R.string.support_pl_sub),
                    primaryTone = true,
                    onClick = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(URL_SUPPI_PL))) },
                )
                Spacer(Modifier.height(10.dp))
                SupportTile(
                    badge = "🌐",
                    title = stringResource(R.string.support_global_title),
                    subtitle = stringResource(R.string.support_global_sub),
                    primaryTone = false,
                    onClick = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(URL_KOFI_GLOBAL))) },
                )
            }

            // ---------------- 2. Language & Region ----------------
            Group(stringResource(R.string.settings_language_section)) {
                Choice(
                    title = stringResource(R.string.settings_app_language),
                    value = appLang,
                    options = listOf(
                        "system" to stringResource(R.string.lang_system),
                        "pl" to "Polski",
                        "en" to "English",
                        "de" to "Deutsch",
                        "es" to "Español",
                        "fr" to "Français",
                        "uk" to "Українська",
                    ),
                ) {
                    appLang = it
                    AppLocale.apply(it)
                }
                Choice(
                    title = stringResource(R.string.settings_speech_language),
                    value = speechLang,
                    options = listOf(
                        "app" to stringResource(R.string.speech_lang_match_app),
                        "auto" to stringResource(R.string.speech_lang_auto),
                        "pl" to "Polski",
                        "en" to "English",
                        "de" to "Deutsch",
                        "es" to "Español",
                        "fr" to "Français",
                        "uk" to "Українська",
                    ),
                ) {
                    speechLang = it
                    s.speechLanguage = it
                }
            }

            // ---------------- 3. On-device AI & Profiles ----------------
            Group(stringResource(R.string.settings_ai_section)) {
                val activeProfile = remember(tick, s.modelProfile) { Models.activeProfile() }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.secondaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            when {
                                LocalAi.ready && LocalAi.proven -> stringResource(R.string.ai_status_ready)
                                LocalAi.ready -> stringResource(R.string.ai_status_untested)
                                else -> stringResource(R.string.ai_status_not_setup)
                            },
                            color = cs.onSecondaryContainer,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(R.string.ai_active_profile_fmt, stringResource(activeProfile.titleRes)),
                            color = cs.primary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(LocalAi.statusLine, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Pill(stringResource(R.string.btn_manage_models), { nav.push(Screen.Models) }, Modifier.fillMaxWidth(), filled = false)
                Spacer(Modifier.height(6.dp))
                Toggle(
                    stringResource(R.string.settings_auto_analyze),
                    stringResource(R.string.settings_auto_analyze_sub),
                    auto,
                ) { auto = it; s.autoAnalyze = it }
            }

            // ---------------- 4. Backup & Data Transfer (.zip) ----------------
            Group(stringResource(R.string.settings_backup_section)) {
                Text(
                    stringResource(R.string.settings_backup_desc),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Pill(
                    text = stringResource(R.string.btn_export_backup),
                    onClick = { exportLauncher.launch(BackupManager.suggestedFileName()) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !backupBusy,
                )
                Spacer(Modifier.height(8.dp))
                Pill(
                    text = stringResource(R.string.btn_restore_backup),
                    onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                    modifier = Modifier.fillMaxWidth(),
                    filled = false,
                    enabled = !backupBusy,
                )
                if (backupBusy) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                }
                backupStatus?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        msg,
                        color = if (backupIsError) cs.error else cs.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // ---------------- 5. Appearance (Material Design 3) ----------------
            Group(stringResource(R.string.settings_appearance_section)) {
                Choice(
                    stringResource(R.string.settings_theme),
                    theme.toString(),
                    listOf(
                        "0" to stringResource(R.string.theme_system),
                        "1" to stringResource(R.string.theme_light),
                        "2" to stringResource(R.string.theme_dark),
                    ),
                ) {
                    theme = it.toInt(); s.theme = theme; onTheme(theme)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Toggle(
                        stringResource(R.string.settings_dynamic_colors),
                        stringResource(R.string.settings_dynamic_colors_sub),
                        dynamicCol,
                    ) {
                        dynamicCol = it; s.dynamicColors = it; onDynamicColors(it)
                    }
                }
                Toggle(
                    stringResource(R.string.settings_show_filters),
                    stringResource(R.string.settings_show_filters_sub),
                    filters,
                ) { filters = it; s.showFilters = it }
            }

            // ---------------- 7. Capture Shortcuts ----------------
            Group(stringResource(R.string.settings_shortcuts_section)) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_key_service), color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (serviceOn) stringResource(R.string.state_on)
                                else stringResource(R.string.settings_key_service_sub),
                                color = cs.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Pill(
                            if (serviceOn) stringResource(R.string.btn_manage) else stringResource(R.string.btn_turn_on),
                            {
                                if (serviceOn) open(ctx, Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) else disclose = true
                            },
                            filled = !serviceOn,
                        )
                    }
                }
                if (!serviceOn && Build.VERSION.SDK_INT >= 33) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.tertiaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                stringResource(R.string.restricted_setting_title),
                                color = cs.onTertiaryContainer,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                stringResource(R.string.restricted_setting_steps),
                                color = cs.onTertiaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(stringResource(R.string.btn_app_info), {
                                    open(ctx, Intent(SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                                })
                                Pill(stringResource(R.string.btn_accessibility), { open(ctx, Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) }, filled = false)
                            }
                        }
                    }
                }
                if (disclose) {
                    A11yDisclosureDialog(
                        onAccept = { disclose = false; open(ctx, Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        onDismiss = { disclose = false },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Toggle(
                    stringResource(R.string.settings_vol_shortcut),
                    stringResource(R.string.settings_vol_shortcut_sub),
                    volume,
                ) { volume = it; s.volumeShortcut = it }
                if (volume) {
                    Choice(
                        stringResource(R.string.settings_double_press),
                        dbl,
                        listOf(
                            "screenshot" to stringResource(R.string.action_screenshot),
                            "open" to stringResource(R.string.action_open_menu),
                        ),
                    ) { dbl = it; s.doublePressAction = it }
                    Choice(
                        stringResource(R.string.settings_hold),
                        hold,
                        listOf(
                            "voice" to stringResource(R.string.action_record_voice),
                            "none" to stringResource(R.string.action_none_vol),
                        ),
                    ) { hold = it; s.holdAction = it }
                }
                Toggle(
                    stringResource(R.string.settings_floating_btn),
                    stringResource(R.string.settings_floating_btn_sub),
                    floating,
                ) { floating = it; s.floatingButton = it }
                Toggle(
                    stringResource(R.string.settings_notif_shortcut),
                    stringResource(R.string.settings_notif_shortcut_sub),
                    notif,
                ) {
                    notif = it; s.notificationShortcut = it
                    if (it) Notifications.showShortcut(ctx) else Notifications.hideShortcut(ctx)
                }
                Spacer(Modifier.height(4.dp))
                ActionRow(
                    stringResource(R.string.settings_qs_tile),
                    stringResource(R.string.settings_qs_tile_sub),
                    stringResource(R.string.btn_add),
                ) { requestTile(ctx) }
                ActionRow(
                    stringResource(R.string.settings_home_shortcut),
                    stringResource(R.string.settings_home_shortcut_sub),
                    stringResource(R.string.btn_pin),
                ) { pinShortcut(ctx) }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_assistant), color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (assistantOn) stringResource(R.string.settings_assistant_on)
                                else stringResource(R.string.settings_assistant_off),
                                color = cs.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Pill(
                            if (assistantOn) stringResource(R.string.btn_manage) else stringResource(R.string.btn_setup),
                            { openAssistantSettings(ctx) },
                            filled = !assistantOn,
                        )
                    }
                }
                Choice(
                    stringResource(R.string.settings_assistant_opens),
                    assist,
                    listOf(
                        "menu" to stringResource(R.string.action_open_menu),
                        "screenshot" to stringResource(R.string.action_screenshot),
                        "voice" to stringResource(R.string.action_record_voice),
                        "note" to stringResource(R.string.action_new_note),
                    ),
                ) { assist = it; s.assistAction = it }
                Toggle(
                    stringResource(R.string.settings_haptics),
                    stringResource(R.string.settings_haptics_sub),
                    haptics,
                ) { haptics = it; s.haptics = it }
            }

            // ---------------- 8. Photos & Links ----------------
            Group(stringResource(R.string.settings_photos_links_section)) {
                var mediaLoc by remember(tick) {
                    mutableStateOf(
                        Build.VERSION.SDK_INT < 29 ||
                            ctx.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    )
                }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mediaLoc = it }
                ActionRow(
                    stringResource(R.string.settings_photo_loc),
                    if (mediaLoc) stringResource(R.string.settings_photo_loc_on)
                    else stringResource(R.string.settings_photo_loc_off),
                    if (mediaLoc) stringResource(R.string.btn_manage) else stringResource(R.string.btn_allow),
                ) {
                    if (mediaLoc) open(ctx, Intent(SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                    else ask.launch(android.Manifest.permission.ACCESS_MEDIA_LOCATION)
                }
                Toggle(
                    stringResource(R.string.settings_link_previews),
                    stringResource(R.string.settings_link_previews_sub),
                    linkPreviews,
                ) { linkPreviews = it; s.linkPreviews = if (it) "on" else "off" }
            }

            // ---------------- 9. Tasks & Reminders ----------------
            Group(stringResource(R.string.settings_reminders_section)) {
                Toggle(
                    stringResource(R.string.settings_reminders_toggle),
                    stringResource(R.string.settings_reminders_sub),
                    reminders,
                ) {
                    reminders = it; s.reminders = it
                    if (it && Build.VERSION.SDK_INT >= 31) {
                        val am = ctx.getSystemService(android.app.AlarmManager::class.java)
                        if (!am.canScheduleExactAlarms()) {
                            open(ctx, Intent(SysSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName)))
                        }
                    }
                    Reminders.rescheduleAll(ctx)
                }
                if (reminders) {
                    Choice(
                        stringResource(R.string.settings_remind_time),
                        lead.toString(),
                        listOf(
                            "0" to stringResource(R.string.lead_0),
                            "5" to stringResource(R.string.lead_5),
                            "10" to stringResource(R.string.lead_10),
                            "30" to stringResource(R.string.lead_30),
                            "60" to stringResource(R.string.lead_60),
                        ),
                    ) {
                        lead = it.toInt(); s.reminderLeadMinutes = lead; Reminders.rescheduleAll(ctx)
                    }
                }
            }

            // ---------------- 10. Storage & Trash ----------------
            Group(stringResource(R.string.settings_storage_section)) {
                Text(stringResource(R.string.settings_storage_desc), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                ActionRow(
                    stringResource(R.string.trash_title),
                    stringResource(R.string.settings_trash_sub),
                    stringResource(R.string.btn_open),
                ) { nav.push(Screen.Trash) }
            }

            // ---------------- 11. About & Open-Source Fork Note (very bottom) ----------------
            Group(stringResource(R.string.settings_about_section)) {
                Text(stringResource(R.string.app_name) + " " + versionName(ctx), color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.settings_about_fork_note), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    // Confirmation dialog before restoring a .zip backup
    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.backup_restore_confirm_title)) },
            text = { Text(stringResource(R.string.backup_restore_confirm_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val targetUri = uri
                        pendingRestoreUri = null
                        backupBusy = true
                        backupIsError = false
                        backupStatus = AppLocale.string(ctx, R.string.backup_restoring)
                        scope.launch(Dispatchers.IO) {
                            try {
                                val (count, restoredLang) = BackupManager.restoreZip(ctx, targetUri)
                                val okMsg = AppLocale.string(ctx, R.string.backup_restore_ok, count)
                                withContext(Dispatchers.Main) {
                                    // Refresh local screen states from restored settings
                                    linkPreviews = s.linkPreviews == "on"
                                    auto = s.autoAnalyze
                                    speechLang = s.speechLanguage
                                    theme = s.theme
                                    dynamicCol = s.dynamicColors
                                    filters = s.showFilters
                                    haptics = s.haptics
                                    volume = s.volumeShortcut
                                    dbl = s.doublePressAction
                                    hold = s.holdAction
                                    floating = s.floatingButton
                                    notif = s.notificationShortcut
                                    assist = s.assistAction
                                    reminders = s.reminders
                                    lead = s.reminderLeadMinutes
                                    onTheme(s.theme)
                                    onDynamicColors(s.dynamicColors)
                                    appLang = restoredLang
                                    AppLocale.apply(restoredLang)

                                    backupBusy = false
                                    backupIsError = false
                                    backupStatus = okMsg
                                    tick++
                                    Toast.makeText(ctx, okMsg, Toast.LENGTH_LONG).show()
                                }
                            } catch (_: InvalidBackupException) {
                                val errMsg = AppLocale.string(ctx, R.string.backup_restore_invalid)
                                withContext(Dispatchers.Main) {
                                    backupBusy = false
                                    backupIsError = true
                                    backupStatus = errMsg
                                    Toast.makeText(ctx, errMsg, Toast.LENGTH_LONG).show()
                                }
                            } catch (e: Exception) {
                                val errMsg = AppLocale.string(ctx, R.string.backup_restore_fail, e.message ?: e.javaClass.simpleName)
                                withContext(Dispatchers.Main) {
                                    backupBusy = false
                                    backupIsError = true
                                    backupStatus = errMsg
                                    Toast.makeText(ctx, errMsg, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.btn_restore_confirm), color = cs.primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }
}

@Composable
private fun SupportTile(
    badge: String,
    title: String,
    subtitle: String,
    primaryTone: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val container = if (primaryTone) cs.primaryContainer.copy(alpha = 0.65f) else cs.secondaryContainer.copy(alpha = 0.6f)
    val badgeBg = if (primaryTone) cs.primary else cs.secondary
    val badgeFg = if (primaryTone) cs.onPrimary else cs.onSecondary
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = container,
        border = BorderStroke(1.dp, cs.primary.copy(alpha = if (primaryTone) 0.35f else 0.18f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { Haptics.tap(ctx); onClick() },
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(badge, color = badgeFg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = cs.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(8.dp))
            Text("↗", color = cs.primary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Spacer(Modifier.height(18.dp))
    SectionLabel(title, Modifier.padding(start = 6.dp, bottom = 8.dp))
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = LocalTones.current.card,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun Toggle(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val change: (Boolean) -> Unit = { Haptics.tap(ctx); onChange(it) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { change(!value) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
            sub?.let { Text(it, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = value, onCheckedChange = change)
    }
}

@Composable
private fun Choice(title: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { open = true }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                options.firstOrNull { it.first == value }?.second ?: value,
                color = cs.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (k, label) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            fontWeight = if (k == value) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (k == value) cs.primary else cs.onSurface,
                        )
                    },
                    onClick = { open = false; if (k != value) onPick(k) },
                )
            }
        }
    }
}

@Composable
private fun ActionRow(title: String, sub: String, button: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
            Text(sub, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(10.dp))
        Pill(button, onClick, filled = false)
    }
}

private fun open(ctx: Context, i: Intent) {
    try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(ctx, AppLocale.string(ctx, R.string.err_setting_unavailable), Toast.LENGTH_SHORT).show()
    }
}

fun keyServiceEnabled(ctx: Context): Boolean {
    if (KeyService.instance != null) return true
    val enabled = SysSettings.Secure.getString(ctx.contentResolver, SysSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(ctx, KeyService::class.java).flattenToString()
    return enabled.split(':').any { it.equals(me, ignoreCase = true) }
}

private fun isDefaultAssistant(ctx: Context): Boolean {
    val v = SysSettings.Secure.getString(ctx.contentResolver, "voice_interaction_service") ?: return false
    return v.startsWith(ctx.packageName + "/")
}

private fun openAssistantSettings(ctx: Context) {
    val tries = listOf(
        Intent(SysSettings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(SysSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(SysSettings.ACTION_SETTINGS),
    )
    for (i in tries) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
    }
}

private fun requestTile(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 33) {
        val sbm = ctx.getSystemService(StatusBarManager::class.java)
        sbm.requestAddTileService(
            ComponentName(ctx, CaptureTile::class.java),
            AppLocale.string(ctx, R.string.tile_label),
            AndroidIcon.createWithResource(ctx, R.drawable.ic_tile),
            ctx.mainExecutor,
        ) { code ->
            val msg = when (code) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> AppLocale.string(ctx, R.string.tile_added)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> AppLocale.string(ctx, R.string.tile_already_added)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> AppLocale.string(ctx, R.string.tile_not_added)
                else -> AppLocale.string(ctx, R.string.tile_manual_hint)
            }
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    } else {
        Toast.makeText(ctx, AppLocale.string(ctx, R.string.tile_manual_hint), Toast.LENGTH_LONG).show()
    }
}

private fun pinShortcut(ctx: Context) {
    val sm = ctx.getSystemService(ShortcutManager::class.java)
    if (sm == null || !sm.isRequestPinShortcutSupported) {
        Toast.makeText(ctx, AppLocale.string(ctx, R.string.err_pin_unsupported), Toast.LENGTH_LONG).show()
        return
    }
    val intent = Intent(CaptureActivity.ACTION).setClass(ctx, CaptureActivity::class.java).putExtra("mode", "menu")
    val info = ShortcutInfo.Builder(ctx, "pin_mindmylo_capture")
        .setShortLabel(AppLocale.string(ctx, R.string.tile_label))
        .setLongLabel(AppLocale.string(ctx, R.string.shortcut_pin_long))
        .setIcon(AndroidIcon.createWithResource(ctx, R.mipmap.ic_launcher))
        .setIntent(intent)
        .build()
    sm.requestPinShortcut(info, null)
}

private fun versionName(ctx: Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
} catch (_: Exception) { "" }
