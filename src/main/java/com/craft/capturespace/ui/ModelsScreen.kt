package com.craft.capturespace.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.AiException
import com.craft.capturespace.ai.LocalAi
import com.craft.capturespace.ai.ModelFile
import com.craft.capturespace.ai.ModelProfile
import com.craft.capturespace.ai.ModelState
import com.craft.capturespace.ai.Models
import com.craft.capturespace.capture.Documents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hardware-aware AI model manager: 3 RAM-matched profiles (Light 0.8B, Balanced 2B, Flagship/Max 4B),
 * device RAM badge, 1-click profile switching, SHA-256 verification and unused-model cleanup.
 */
@Composable
fun ModelsScreen(nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val s = App.instance.settings
    var wifiOnly by remember { mutableStateOf(s.modelsWifiOnly) }
    var activeProfileId by remember { mutableStateOf(Models.activeProfile().id) }
    var importMsg by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var testing by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf<String?>(null) }
    var showNotices by remember { mutableStateOf(false) }

    val ramLabel = remember { Models.deviceRamLabel(ctx) }
    val recommendedId = remember { Models.recommendedProfileId(ctx) }
    val under10Gb = remember { Models.isUnder10GbRam(ctx) }

    LaunchedEffect(Unit) { Models.refresh(ctx) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importMsg = AppLocale.string(ctx, R.string.models_importing)
            Models.import(ctx, uri) { importMsg = it; tick++ }
        }
    }

    val stateSnapshot = Models.state.toMap()
    val usedBytes = remember(tick, stateSnapshot, activeProfileId) { Models.diskUsed(ctx) }
    val unusedBytes = remember(tick, stateSnapshot, activeProfileId) { Models.unusedDiskBytes(ctx) }
    val retired = remember(tick) { Models.retiredPresent(ctx) }

    Column(Modifier.fillMaxSize().background(cs.background)) {
        TopBar(stringResource(R.string.models_title), nav)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Text(
                stringResource(R.string.models_intro),
                color = cs.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
            )

            // Detected device RAM banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Ico.Sparkle, cs.primary, 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.models_device_ram_fmt, ramLabel),
                        color = cs.onSecondaryContainer,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Wi-Fi only switch
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = LocalTones.current.card,
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { wifiOnly = !wifiOnly; s.modelsWifiOnly = wifiOnly },
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.models_wifi_only), color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.models_wifi_only_sub), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it; s.modelsWifiOnly = it })
                }
            }

            Spacer(Modifier.height(16.dp))

            // 3 Hardware-matched Performance Profile cards
            Models.PROFILES.forEach { profile ->
                ProfileCard(
                    profile = profile,
                    isActive = activeProfileId == profile.id,
                    isRecommended = recommendedId == profile.id,
                    showRamWarning = profile.id == Models.PROFILE_MAX.id && under10Gb,
                    ramLabel = ramLabel,
                    onSelectActive = {
                        Models.setActiveProfile(ctx, profile.id)
                        activeProfileId = profile.id
                        testMsg = null
                        tick++
                    },
                    onDownloadProfile = {
                        Models.downloadProfile(ctx, profile)
                    },
                    onChanged = { tick++ },
                )
                Spacer(Modifier.height(14.dp))
            }

            // Storage management & Unused model cleanup
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = LocalTones.current.card,
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.models_disk_used_fmt, bytes(usedBytes)),
                        color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.models_engine_status_fmt, LocalAi.statusLine),
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (unusedBytes > 0L) {
                        Spacer(Modifier.height(10.dp))
                        Pill(
                            text = stringResource(R.string.btn_free_unused_models, bytes(unusedBytes)),
                            onClick = {
                                val removed = Models.deleteUnusedModels(ctx)
                                if (removed.isNotEmpty()) {
                                    importMsg = AppLocale.string(ctx, R.string.unused_models_removed_fmt, removed.joinToString())
                                }
                                tick++
                            },
                            modifier = Modifier.fillMaxWidth(),
                            filled = false,
                            danger = true,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Pill(
                        stringResource(R.string.btn_import_model),
                        { picker.launch(arrayOf("*/*")) },
                        Modifier.fillMaxWidth(),
                        filled = false,
                    )
                    importMsg?.let {
                        Text(it, color = cs.primary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Pill(
                        if (testing) stringResource(R.string.models_checking_engine) else stringResource(R.string.btn_check_engine),
                        {
                            testing = true; testMsg = null
                            App.instance.scope.launch {
                                val r = try {
                                    LocalAi.selfTest(ctx)
                                } catch (e: AiException) {
                                    AppLocale.string(ctx, R.string.selftest_failed) + e.userMessage
                                } catch (e: Throwable) {
                                    AppLocale.string(ctx, R.string.selftest_failed) + (e.message ?: e.javaClass.simpleName)
                                }
                                withContext(Dispatchers.Main) { testMsg = r; testing = false; tick++ }
                            }
                        },
                        Modifier.fillMaxWidth(),
                        filled = false,
                        enabled = LocalAi.ready && !testing,
                    )
                    testMsg?.let {
                        Text(it, color = cs.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    Text(
                        stringResource(R.string.models_check_desc),
                        color = cs.outline,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    if (retired.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Pill(
                            stringResource(R.string.btn_delete_retired_fmt, bytes(retired.sumOf { it.length() })),
                            {
                                val gone = Models.deleteRetired(ctx)
                                if (gone.isNotEmpty()) {
                                    importMsg = AppLocale.string(ctx, R.string.unused_models_removed_fmt, gone.joinToString())
                                }
                                tick++
                            },
                            Modifier.fillMaxWidth(),
                            filled = false,
                            danger = true,
                            enabled = LocalAi.proven,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.models_supported_docs_fmt, Documents.SUPPORTED.joinToString()),
                color = cs.outline,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.models_licences_info),
                color = cs.outline,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))
            Pill(
                if (showNotices) stringResource(R.string.btn_hide_licences) else stringResource(R.string.btn_show_licences),
                { showNotices = !showNotices },
                Modifier.fillMaxWidth(),
                filled = false,
            )
            if (showNotices) {
                val notices = remember {
                    try { ctx.assets.open("NOTICES.txt").bufferedReader().readText() } catch (_: Exception) { "NOTICES.txt" }
                }
                Text(notices, color = cs.outline, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun ProfileCard(
    profile: ModelProfile,
    isActive: Boolean,
    isRecommended: Boolean,
    showRamWarning: Boolean,
    ramLabel: String,
    onSelectActive: () -> Unit,
    onDownloadProfile: () -> Unit,
    onChanged: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val border = if (isActive) BorderStroke(2.dp, cs.primary) else BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f))
    val missingAny = profile.files.any {
        val st = Models.stateOf(it)
        st !is ModelState.Ready && st !is ModelState.Downloading && st !is ModelState.Verifying
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = LocalTones.current.card,
        border = border,
        tonalElevation = if (isActive) 3.dp else 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            // Badges row (Active / Recommended for your phone)
            if (isActive || isRecommended) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    if (isActive) {
                        ProfileBadge(
                            text = stringResource(R.string.badge_active),
                            containerColor = cs.primary,
                            contentColor = cs.onPrimary,
                        )
                    }
                    if (isRecommended) {
                        ProfileBadge(
                            text = stringResource(R.string.badge_recommended),
                            containerColor = cs.tertiaryContainer,
                            contentColor = cs.onTertiaryContainer,
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(profile.titleRes),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    bytes(profile.totalBytes),
                    color = cs.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(profile.descRes),
                color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            if (showRamWarning) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.profile_max_ram_warning, ramLabel),
                        color = cs.onTertiaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            profile.files.forEachIndexed { idx, file ->
                if (idx > 0) Spacer(Modifier.height(8.dp))
                ModelRow(file, onChanged = onChanged)
            }

            if (missingAny || !isActive) {
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (missingAny) {
                        Pill(
                            text = stringResource(R.string.btn_download_profile),
                            onClick = onDownloadProfile,
                            modifier = Modifier.fillMaxWidth(),
                            filled = isActive,
                        )
                    }
                    if (!isActive) {
                        Pill(
                            text = stringResource(R.string.btn_set_active),
                            onClick = onSelectActive,
                            modifier = Modifier.fillMaxWidth(),
                            filled = !missingAny,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileBadge(text: String, containerColor: androidx.compose.ui.graphics.Color, contentColor: androidx.compose.ui.graphics.Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ModelRow(m: ModelFile, onChanged: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val st = Models.stateOf(m)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(m.name, color = cs.onSurface, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text("${stringResource(m.purposeRes)} · ${bytes(m.bytes)}", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            when (st) {
                is ModelState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { (st.done.toFloat() / st.total.coerceAtLeast(1L)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.model_progress_of, bytes(st.done), bytes(st.total)),
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Pill(stringResource(R.string.btn_cancel), { Models.cancel(m); onChanged() }, filled = false)
                    }
                }
                ModelState.Verifying -> Text(stringResource(R.string.model_verifying), color = cs.primary, style = MaterialTheme.typography.bodySmall)
                ModelState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.model_ready), color = cs.primary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    Pill(stringResource(R.string.btn_delete), { Models.delete(ctx, m); onChanged() }, filled = false, danger = true)
                }
                ModelState.Missing -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.model_missing), color = cs.outline, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Pill(stringResource(R.string.btn_download), { Models.download(ctx, m) })
                }
                is ModelState.Failed -> Column {
                    Text(st.message, color = cs.error, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(stringResource(R.string.btn_retry), { Models.download(ctx, m) })
                        Pill(stringResource(R.string.btn_delete), { Models.delete(ctx, m); onChanged() }, filled = false, danger = true)
                    }
                }
            }
        }
    }
}

private fun bytes(n: Long): String = when {
    n >= 1_000_000_000L -> String.format(AppLocale.activeLocale(), "%.2f GB", n / 1_000_000_000.0)
    n >= 1_000_000L -> String.format(AppLocale.activeLocale(), "%.0f MB", n / 1_000_000.0)
    else -> String.format(AppLocale.activeLocale(), "%.0f KB", n / 1_000.0)
}
