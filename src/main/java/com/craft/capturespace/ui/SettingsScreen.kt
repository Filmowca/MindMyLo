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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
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
import com.craft.capturespace.data.BackupReminderWorker
import com.craft.capturespace.data.InvalidBackupException
import com.craft.capturespace.data.Notifications
import com.craft.capturespace.data.Reminders
import com.craft.capturespace.data.UpdateChecker
import com.craft.capturespace.shortcuts.CaptureTile
import com.craft.capturespace.shortcuts.EdgePanelService
import com.craft.capturespace.shortcuts.Haptics
import com.craft.capturespace.shortcuts.KeyService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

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
    val overlayAllowed = remember(tick) { SysSettings.canDrawOverlays(ctx) }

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
    var edgeOn by remember { mutableStateOf(s.edgePanel && SysSettings.canDrawOverlays(ctx)) }
    var pendingEdgeEnable by remember { mutableStateOf(false) }
    var edgeSide by remember { mutableStateOf(s.edgeSide) }
    var edgePos by remember { mutableIntStateOf(s.edgePositionPercent) }
    var edgeTrans by remember { mutableIntStateOf(s.edgeTransparency) }
    var edgeOrder by remember { mutableStateOf(s.orderedAllEdgeActions()) }
    var edgeEnabled by remember { mutableStateOf(s.enabledEdgeActions().toSet()) }
    var disclose by remember { mutableStateOf(false) }
    var notif by remember { mutableStateOf(s.notificationShortcut) }
    var assist by remember { mutableStateOf(s.assistAction) }
    var reminders by remember { mutableStateOf(s.reminders) }
    var lead by remember { mutableIntStateOf(s.reminderLeadMinutes) }
    var calPrompt by remember { mutableStateOf(s.calendarPrompt) }
    var backupRem90 by remember { mutableStateOf(s.quarterlyBackupReminder) }
    var lastBackupMs by remember(tick) { mutableLongStateOf(s.lastBackupExportMs) }
    var autoUpdate by remember { mutableStateOf(s.autoUpdateCheck) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateStatusMsg by remember { mutableStateOf<String?>(null) }
    var updateIsError by remember { mutableStateOf(false) }
    var updateAvailUrl by remember(tick) { mutableStateOf(s.cachedUpdateUrl) }
    var updateAvailLbl by remember(tick) { mutableStateOf(s.cachedUpdateLabel) }

    val scrollState = rememberScrollState()
    var backupGroupY by remember { mutableIntStateOf(0) }
    LaunchedEffect(nav.openSettingsSection, backupGroupY) {
        if (nav.openSettingsSection == "backup" && backupGroupY > 0) {
            scrollState.animateScrollTo(backupGroupY)
            nav.openSettingsSection = null
        }
    }

    LaunchedEffect(tick) {
        val allowed = SysSettings.canDrawOverlays(ctx)
        if (pendingEdgeEnable && allowed) {
            pendingEdgeEnable = false
            s.edgePanel = true
            edgeOn = true
            EdgePanelService.sync(ctx)
        } else {
            edgeOn = s.edgePanel && allowed
            if (s.edgePanel && allowed) EdgePanelService.sync(ctx)
        }
    }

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
                        lastBackupMs = s.lastBackupExportMs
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
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp),
        ) {
            // ---------------- 1. Golden "Buy me a coffee" Support Card (very top of Settings) ----------------
            GoldenCoffeeSupportSection(
                onOpenSuppi = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(URL_SUPPI_PL))) },
                onOpenKofi = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(URL_KOFI_GLOBAL))) },
            )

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
            Group(
                title = stringResource(R.string.settings_backup_section),
                modifier = Modifier.onGloballyPositioned { backupGroupY = it.positionInParent().y.toInt() },
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.errorContainer,
                    border = BorderStroke(1.5.dp, cs.error.copy(alpha = 0.80f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(cs.error),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Ico.Warning, cs.onError, 20.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.backup_warning_title),
                                color = cs.onErrorContainer,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.backup_warning_msg),
                                color = cs.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.settings_backup_desc),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (lastBackupMs > 0L) {
                    val formatted = remember(lastBackupMs) {
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastBackupMs))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.settings_backup_last_fmt, formatted),
                        color = cs.primary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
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
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                Spacer(Modifier.height(4.dp))
                Toggle(
                    stringResource(R.string.settings_backup_reminder_90d),
                    stringResource(R.string.settings_backup_reminder_90d_sub),
                    backupRem90,
                ) {
                    backupRem90 = it
                    s.quarterlyBackupReminder = it
                    BackupReminderWorker.sync(ctx)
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

            // ---------------- 6. Samsung-style Swipe Edge Panel (SYSTEM_ALERT_WINDOW) ----------------
            Group(stringResource(R.string.settings_edge_section)) {
                Toggle(
                    stringResource(R.string.settings_edge_toggle),
                    stringResource(R.string.settings_edge_toggle_sub),
                    edgeOn,
                ) { wantOn ->
                    if (wantOn) {
                        if (SysSettings.canDrawOverlays(ctx)) {
                            pendingEdgeEnable = false
                            edgeOn = true
                            s.edgePanel = true
                            EdgePanelService.sync(ctx)
                        } else {
                            pendingEdgeEnable = true
                            requestOverlayPermission(ctx)
                        }
                    } else {
                        pendingEdgeEnable = false
                        edgeOn = false
                        s.edgePanel = false
                        EdgePanelService.sync(ctx)
                    }
                }
                if (!overlayAllowed) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                Haptics.tap(ctx)
                                pendingEdgeEnable = true
                                requestOverlayPermission(ctx)
                            },
                    ) {
                        Text(
                            stringResource(R.string.settings_edge_perm_needed),
                            color = cs.onSecondaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.settings_edge_side),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Chip(
                        text = stringResource(R.string.edge_side_left),
                        selected = edgeSide == "left",
                        onClick = { edgeSide = "left"; s.edgeSide = "left" },
                    )
                    Chip(
                        text = stringResource(R.string.edge_side_right),
                        selected = edgeSide != "left",
                        onClick = { edgeSide = "right"; s.edgeSide = "right" },
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(R.string.settings_edge_position_fmt, edgePos),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = edgePos.toFloat(),
                    onValueChange = {
                        val v = it.roundToInt().coerceIn(10, 90)
                        edgePos = v
                        s.edgePositionPercent = v
                    },
                    valueRange = 10f..90f,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_edge_transparency_fmt, edgeTrans),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = edgeTrans.toFloat(),
                    onValueChange = {
                        val v = it.roundToInt().coerceIn(0, 80)
                        edgeTrans = v
                        s.edgeTransparency = v
                    },
                    valueRange = 0f..80f,
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.settings_edge_sectors_title),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.settings_edge_sectors_sub),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    edgeOrder.forEachIndexed { idx, actionId ->
                        val isEnabled = actionId in edgeEnabled
                        val (ico, labelRes, subRes) = when (actionId) {
                            "voice" -> Triple(Ico.Mic, R.string.edge_action_voice, R.string.shortcut_voice)
                            "screen" -> Triple(Ico.Screen, R.string.edge_action_screen, R.string.shortcut_screen)
                            "note" -> Triple(Ico.Note, R.string.edge_action_note, R.string.shortcut_note)
                            else -> Triple(Ico.Camera, R.string.edge_action_camera, R.string.shortcut_photo)
                        }
                        val toggleAction: () -> Unit = {
                            if (!isEnabled) {
                                val next = edgeEnabled + actionId
                                edgeEnabled = next
                                s.saveEdgeActionsConfig(edgeOrder, next)
                                Haptics.tap(ctx)
                            } else if (edgeEnabled.size > 1) {
                                val next = edgeEnabled - actionId
                                edgeEnabled = next
                                s.saveEdgeActionsConfig(edgeOrder, next)
                                Haptics.tap(ctx)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isEnabled) cs.surfaceContainerHigh else cs.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (isEnabled) cs.primary.copy(alpha = 0.35f) else cs.outlineVariant.copy(alpha = 0.35f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { toggleAction() },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isEnabled,
                                    onCheckedChange = { toggleAction() },
                                    enabled = !isEnabled || edgeEnabled.size > 1,
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    ico,
                                    tint = if (isEnabled) cs.primary else cs.onSurfaceVariant,
                                    size = 20.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(labelRes),
                                        color = if (isEnabled) cs.onSurface else cs.onSurfaceVariant,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        stringResource(subRes),
                                        color = cs.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (idx > 0) {
                                            val list = edgeOrder.toMutableList()
                                            val tmp = list[idx - 1]
                                            list[idx - 1] = list[idx]
                                            list[idx] = tmp
                                            edgeOrder = list
                                            s.saveEdgeActionsConfig(list, edgeEnabled)
                                            Haptics.tap(ctx)
                                        }
                                    },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Ico.ArrowUp,
                                        tint = if (idx > 0) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f),
                                        size = 18.dp,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (idx < edgeOrder.lastIndex) {
                                            val list = edgeOrder.toMutableList()
                                            val tmp = list[idx + 1]
                                            list[idx + 1] = list[idx]
                                            list[idx] = tmp
                                            edgeOrder = list
                                            s.saveEdgeActionsConfig(list, edgeEnabled)
                                            Haptics.tap(ctx)
                                        }
                                    },
                                    enabled = idx < edgeOrder.lastIndex,
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Ico.ArrowDown,
                                        tint = if (idx < edgeOrder.lastIndex) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f),
                                        size = 18.dp,
                                    )
                                }
                            }
                        }
                    }
                }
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
                Toggle(
                    stringResource(R.string.settings_calendar_prompt),
                    stringResource(R.string.settings_calendar_prompt_sub),
                    calPrompt,
                ) {
                    calPrompt = it
                    s.calendarPrompt = it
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

            // ---------------- 11. Updates & About (very bottom) ----------------
            Group(stringResource(R.string.settings_about_section)) {
                Text(
                    stringResource(R.string.app_name) + " " + versionName(ctx),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(10.dp))
                Pill(
                    text = if (checkingUpdate) stringResource(R.string.update_checking) else stringResource(R.string.btn_check_updates),
                    onClick = {
                        checkingUpdate = true
                        updateIsError = false
                        updateStatusMsg = null
                        scope.launch {
                            when (val res = UpdateChecker.checkNow(ctx)) {
                                is UpdateChecker.Outcome.UpdateAvailable -> {
                                    checkingUpdate = false
                                    updateAvailUrl = res.downloadUrl
                                    updateAvailLbl = res.versionLabel
                                    updateStatusMsg = AppLocale.string(ctx, R.string.update_available_msg, res.versionLabel)
                                }
                                is UpdateChecker.Outcome.UpToDate -> {
                                    checkingUpdate = false
                                    updateAvailUrl = ""
                                    updateAvailLbl = ""
                                    updateStatusMsg = AppLocale.string(ctx, R.string.update_up_to_date_fmt, res.currentVersion)
                                }
                                is UpdateChecker.Outcome.Error -> {
                                    checkingUpdate = false
                                    updateIsError = true
                                    updateStatusMsg = AppLocale.string(ctx, R.string.update_check_failed_fmt, res.message)
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    filled = false,
                    enabled = !checkingUpdate,
                )
                if (checkingUpdate) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                }
                if (updateAvailUrl.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                stringResource(R.string.update_available_title),
                                color = cs.onPrimaryContainer,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                stringResource(R.string.update_available_msg, updateAvailLbl.ifBlank { "mindmylo-latest" }),
                                color = cs.onPrimaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(10.dp))
                            Pill(
                                text = stringResource(R.string.btn_download_update),
                                onClick = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(updateAvailUrl))) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                } else {
                    updateStatusMsg?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            msg,
                            color = if (updateIsError) cs.error else cs.primary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Toggle(
                    stringResource(R.string.settings_auto_update),
                    stringResource(R.string.settings_auto_update_sub),
                    autoUpdate,
                ) {
                    autoUpdate = it
                    s.autoUpdateCheck = it
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                Spacer(Modifier.height(10.dp))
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
                                    edgeOn = s.edgePanel && SysSettings.canDrawOverlays(ctx)
                                    edgeSide = s.edgeSide
                                    edgePos = s.edgePositionPercent
                                    edgeTrans = s.edgeTransparency
                                    edgeOrder = s.orderedAllEdgeActions()
                                    edgeEnabled = s.enabledEdgeActions().toSet()
                                    notif = s.notificationShortcut
                                    assist = s.assistAction
                                    reminders = s.reminders
                                    lead = s.reminderLeadMinutes
                                    calPrompt = s.calendarPrompt
                                    backupRem90 = s.quarterlyBackupReminder
                                    lastBackupMs = s.lastBackupExportMs
                                    autoUpdate = s.autoUpdateCheck
                                    BackupReminderWorker.sync(ctx)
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
private fun GoldenCoffeeSupportSection(
    onOpenSuppi: () -> Unit,
    onOpenKofi: () -> Unit,
) {
    val dark = LocalTones.current.dark
    val cardBg = if (dark) Color(0xFF3D3100) else Color(0xFFFFF4C2)
    val cardBorder = if (dark) Color(0xFFF5C518) else Color(0xFFE0AC00)
    val headerFg = if (dark) Color(0xFFFFE07D) else Color(0xFF3B2A00)
    val descFg = if (dark) Color(0xFFEAD796) else Color(0xFF5C4300)
    val iconBadgeBg = Color(0xFFF5C518)
    val iconBadgeFg = Color(0xFF261900)

    Spacer(Modifier.height(18.dp))
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        border = BorderStroke(1.5.dp, cardBorder),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(iconBadgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Ico.Coffee, iconBadgeFg, 20.dp)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.settings_support_section),
                    color = headerFg,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.settings_support_desc),
                color = descFg,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            SupportTile(
                badge = "PL",
                title = stringResource(R.string.support_pl_title),
                subtitle = stringResource(R.string.support_pl_sub),
                primaryTone = true,
                dark = dark,
                onClick = onOpenSuppi,
            )
            Spacer(Modifier.height(10.dp))
            SupportTile(
                badge = "🌐",
                title = stringResource(R.string.support_global_title),
                subtitle = stringResource(R.string.support_global_sub),
                primaryTone = false,
                dark = dark,
                onClick = onOpenKofi,
            )
        }
    }
}

@Composable
private fun SupportTile(
    badge: String,
    title: String,
    subtitle: String,
    primaryTone: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val container = when {
        dark && primaryTone -> Color(0xFF544300)
        dark -> Color(0xFF493A00)
        primaryTone -> Color(0xFFFFE585)
        else -> Color(0xFFFFFAEA)
    }
    val borderColor = if (dark) {
        Color(0xFFF5C518).copy(alpha = if (primaryTone) 0.75f else 0.45f)
    } else {
        Color(0xFFD49E00).copy(alpha = if (primaryTone) 0.75f else 0.45f)
    }
    val badgeBg = if (primaryTone) Color(0xFFF5C518) else if (dark) Color(0xFF6B5600) else Color(0xFFFFECB3)
    val badgeFg = if (primaryTone) Color(0xFF261900) else if (dark) Color(0xFFFFE585) else Color(0xFF3B2A00)
    val titleFg = if (dark) Color(0xFFFFF5CC) else Color(0xFF261900)
    val subFg = if (dark) Color(0xFFE8D592) else Color(0xFF5C4300)
    val arrowFg = if (dark) Color(0xFFF5C518) else Color(0xFF7A5900)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = container,
        border = BorderStroke(1.dp, borderColor),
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
                Text(title, color = titleFg, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = subFg, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Ico.Coffee, arrowFg, 18.dp)
            Spacer(Modifier.width(6.dp))
            Text("↗", color = arrowFg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun requestOverlayPermission(ctx: Context) {
    val specific = Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(specific)
    } catch (_: Exception) {
        open(ctx, Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION))
    }
}

@Composable
private fun Group(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(modifier) {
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
