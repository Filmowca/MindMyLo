package com.craft.capturespace.ui

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.LocalAi
import com.craft.capturespace.ai.PhotoInfo
import com.craft.capturespace.ai.Pipeline
import com.craft.capturespace.capture.Importer
import com.craft.capturespace.capture.LinkPreview
import com.craft.capturespace.data.Card
import com.craft.capturespace.data.Meta
import com.craft.capturespace.data.Reminders
import com.craft.capturespace.data.Status
import com.craft.capturespace.data.TYPE_IMAGE
import com.craft.capturespace.data.TYPE_NOTE
import com.craft.capturespace.data.TYPE_VOICE
import com.craft.capturespace.shortcuts.Haptics
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun DetailScreen(nav: Nav, id: Long) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    val cardState by repoState(id) { it.card(id) }
    val card = cardState ?: return Box(Modifier.fillMaxSize().background(cs.background))
    val items by repoState(id) { it.itemsForCard(id) }
    val related by repoState(id, card.embedding?.size) { Pipeline.related(card) }
    val inCollections by repoState(id) { r -> r.cardCollectionIds(id).mapNotNull { r.collection(it) } }
    var menu by remember { mutableStateOf(false) }
    var addTo by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editingTitle by remember { mutableStateOf(false) }
    var voiceTab by remember { mutableIntStateOf(0) }
    var sharing by remember { mutableStateOf(false) }
    var calTick by remember { mutableIntStateOf(0) }
    val settings = App.instance.settings
    val canShareSummary = card.summary.isNotBlank() || card.note.isNotBlank() || !items.isNullOrEmpty() || card.actions.isNotEmpty()
    val pendingCalItem = remember(items, calTick, settings.calendarPrompt) {
        if (!settings.calendarPrompt) null
        else items.orEmpty().firstOrNull { it.suggested && !it.done && !settings.isCalendarPromptDismissed(it.id) }
    }

    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(Ico.Back, { nav.pop() }, tint = cs.onSurface, description = stringResource(R.string.btn_back))
            Spacer(Modifier.weight(1f))
            if (canShareSummary) {
                IconButton(
                    Ico.Copy,
                    { Export.copySummary(ctx, card, items.orEmpty()) },
                    tint = cs.onSurfaceVariant,
                    description = stringResource(R.string.btn_copy_summary),
                )
            }
            IconButton(Ico.Share, { sharing = true }, tint = cs.onSurfaceVariant, description = stringResource(R.string.btn_share))
            IconButton(Ico.Trash, { confirmDelete = true }, tint = cs.onSurfaceVariant, description = stringResource(R.string.menu_delete_note))
            Box {
                IconButton(Ico.More, { menu = true }, tint = cs.onSurfaceVariant, description = stringResource(R.string.btn_more))
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.menu_edit_title)) }, onClick = { menu = false; editingTitle = true })
                    DropdownMenuItem(text = { Text(stringResource(R.string.dialog_add_collection_title)) }, onClick = { menu = false; addTo = true })
                    if (card.status !in setOf(Status.PROCESSING, Status.UPDATING)) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.menu_reanalyse)) }, onClick = { menu = false; Pipeline.reanalyse(ctx, id) })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.menu_save_md)) }, onClick = { menu = false; Export.saveMarkdown(ctx, card) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.menu_save_pdf)) }, onClick = { menu = false; Export.savePdf(ctx, card) })
                    if (card.type == TYPE_IMAGE) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.menu_save_image)) }, onClick = { menu = false; Export.saveImage(ctx, card) })
                    }
                    if (card.type == TYPE_VOICE) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.menu_save_audio)) }, onClick = { menu = false; Export.saveAudio(ctx, card) })
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_delete_note), color = cs.error) },
                        onClick = { menu = false; confirmDelete = true },
                    )
                }
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(
                text = card.displayTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = cs.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { editingTitle = true }
                    .padding(vertical = 4.dp),
            )
            Text(
                text = listOfNotNull(
                    fullDateTimeLabel(ctx, card.created),
                    card.sourceApp?.let { stringResource(R.string.saved_from_app, it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )

            if (!inCollections.isNullOrEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    inCollections!!.forEach { c -> Chip(c.name) { nav.push(Screen.Collection(c.id)) } }
                }
            }

            Spacer(Modifier.height(14.dp))

            when (card.type) {
                TYPE_IMAGE -> {
                    card.file?.let {
                        CaptureImage(it, 1600, Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), crop = false, keepRatio = true)
                    }
                    card.audio?.takeIf { File(it).exists() }?.let { a ->
                        var showText by remember(card.id) { mutableStateOf(false) }
                        Spacer(Modifier.height(12.dp))
                        Player(a, card.audioMs, emptyList(), onTranscript = { showText = !showText })
                        if (showText) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                card.transcript.ifBlank { stringResource(R.string.no_transcript_yet) },
                                color = if (card.transcript.isBlank()) cs.outline else cs.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                TYPE_VOICE -> card.file?.let {
                    Player(it, card.durationMs, card.marks, onTranscript = { voiceTab = 1 })
                }
                else -> {
                    Meta.link(card.meta)?.let { LinkBlock(card, it) }
                    Meta.doc(card.meta)?.let { d ->
                        d.cover?.takeIf { File(it).exists() }?.let {
                            CaptureImage(it, 900, Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(18.dp)), crop = false, keepRatio = true)
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(
                            listOfNotNull(d.label, d.pages?.let { Meta.count(it, d.unit) }, d.name).joinToString(" · "),
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            AnalysisState(card)

            if (pendingCalItem != null) {
                CalendarPromptBanner(
                    item = pendingCalItem,
                    onAdd = {
                        settings.dismissCalendarPrompt(pendingCalItem.id)
                        calTick++
                        repo.confirmItem(pendingCalItem.id)?.let { confirmed -> Reminders.schedule(ctx, confirmed) }
                        addToCalendar(ctx, pendingCalItem, card)
                    },
                    onSkip = {
                        settings.dismissCalendarPrompt(pendingCalItem.id)
                        calTick++
                    },
                )
                Spacer(Modifier.height(14.dp))
            }

            if (card.hasNotes) {
                if (card.type == TYPE_VOICE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(stringResource(R.string.export_summary), voiceTab == 0) { voiceTab = 0 }
                        Chip(stringResource(R.string.export_transcript), voiceTab == 1) { voiceTab = 1 }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                if (card.type != TYPE_VOICE || voiceTab == 0) {
                    if (card.summary.isNotBlank()) {
                        val summaryTitle = if (Meta.isMeeting(card.meta)) {
                            stringResource(R.string.meeting_minutes_title)
                        } else {
                            stringResource(R.string.export_summary)
                        }
                        CardSection(summaryTitle) {
                            SelectionContainer {
                                Text(
                                    card.summary,
                                    color = cs.onSurface,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(
                                    stringResource(R.string.btn_share_summary),
                                    { Export.shareSummary(ctx, card, items.orEmpty()) },
                                )
                                Pill(
                                    stringResource(R.string.btn_copy_summary),
                                    { Export.copySummary(ctx, card, items.orEmpty()) },
                                    filled = false,
                                )
                            }
                        }
                    }

                    if (!items.isNullOrEmpty()) {
                        CardSection(stringResource(R.string.export_actions)) {
                            items!!.forEach { it2 ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (it2.kind == "task") {
                                        Checkbox(
                                            checked = it2.done,
                                            onCheckedChange = { checked ->
                                                Haptics.tap(ctx)
                                                val updated = it2.copy(done = checked, suggested = false)
                                                repo.updateItem(updated)
                                                if (checked) Reminders.cancel(ctx, updated.id) else Reminders.schedule(ctx, updated)
                                            },
                                        )
                                    } else {
                                        Box(Modifier.padding(12.dp).size(10.dp).clip(CircleShape).background(cs.primary))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            it2.title,
                                            color = if (it2.done) cs.outline else cs.onSurface,
                                            style = MaterialTheme.typography.bodyMedium,
                                            textDecoration = if (it2.done) TextDecoration.LineThrough else null,
                                        )
                                        Text(
                                            (if (it2.kind == "event") stringResource(R.string.kind_event_prefix) else stringResource(R.string.kind_task_prefix)) + whenLabel(ctx, it2),
                                            color = cs.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    if (it2.suggested) {
                                        Pill(stringResource(R.string.btn_save), {
                                            repo.confirmItem(it2.id)?.let { c -> Reminders.schedule(ctx, c) }
                                        }, filled = false)
                                    } else {
                                        IconButton(Ico.Calendar, { addToCalendar(ctx, it2, card) }, description = stringResource(R.string.menu_add_calendar))
                                    }
                                    IconButton(
                                        Ico.Trash,
                                        {
                                            Reminders.cancel(ctx, it2.id)
                                            repo.deleteItem(it2.id)
                                        },
                                        tint = cs.outline,
                                        description = stringResource(R.string.btn_delete),
                                    )
                                }
                            }
                        }
                    } else if (card.actions.isNotEmpty()) {
                        CardSection(stringResource(R.string.export_actions)) {
                            card.actions.forEach { Bullet(it) }
                        }
                    }

                    if (card.details.isNotEmpty()) {
                        val openMapsLabel = stringResource(R.string.open_in_maps)
                        CardSection(stringResource(R.string.export_details)) {
                            card.details.forEach { d ->
                                Row(Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        detailEmoji(d.label)?.let { "$it  ${d.label}" } ?: d.label,
                                        color = cs.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.width(128.dp),
                                    )
                                    val geo = PhotoInfo.parse(d.value)
                                    if (geo != null) {
                                        Text(
                                            d.value,
                                            color = cs.primary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.clickable(onClickLabel = openMapsLabel) {
                                                try {
                                                    ctx.startActivity(
                                                        Intent(
                                                            Intent.ACTION_VIEW,
                                                            Uri.parse("geo:${geo.first},${geo.second}?q=${geo.first},${geo.second}"),
                                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                } catch (_: Exception) {
                                                    Toast.makeText(ctx, AppLocale.string(ctx, R.string.err_no_maps), Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        )
                                    } else {
                                        SelectionContainer {
                                            Text(d.value, color = cs.onSurface, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (card.topics.isNotEmpty()) {
                        CardSection(stringResource(R.string.export_topics)) { card.topics.forEach { Bullet(it) } }
                    }
                    if (card.keyMoments.isNotEmpty()) {
                        CardSection(if (card.type == TYPE_VOICE) stringResource(R.string.export_key_moments) else stringResource(R.string.section_key_points)) {
                            card.keyMoments.forEach { Bullet(it) }
                        }
                    }
                    if (card.tags.isNotEmpty()) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            card.tags.forEach { tag ->
                                AssistChip(
                                    onClick = {},
                                    label = { Text("#$tag") },
                                    shape = RoundedCornerShape(12.dp),
                                )
                            }
                        }
                    }
                } else {
                    CardSection(stringResource(R.string.section_full_transcript)) {
                        SelectionContainer {
                            Text(
                                card.transcript.ifBlank { stringResource(R.string.no_speech_detected) },
                                color = cs.onSurface,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }

            if (Meta.doc(card.meta) != null) DocumentText(card) else NoteEditor(card)

            Spacer(Modifier.height(18.dp))
            SectionLabel(stringResource(R.string.nav_collections))
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = LocalTones.current.card,
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { addTo = true },
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Ico.Plus, cs.onPrimaryContainer, 18.dp) }
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(R.string.dialog_add_collection_title), color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (card.hasNotes) {
                Spacer(Modifier.height(14.dp))
                AiHint()
            }

            if (!related.isNullOrEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionLabel(stringResource(R.string.related_captures_label))
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    related!!.forEach { r ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = LocalTones.current.card,
                            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.width(160.dp).clip(RoundedCornerShape(16.dp)).clickable { nav.push(Screen.Detail(r.id)) },
                        ) {
                            Column {
                                if (r.type == TYPE_IMAGE && r.file != null) CaptureImage(r.file, 300, Modifier.fillMaxWidth().height(90.dp))
                                Text(
                                    r.displayTitle,
                                    color = cs.onSurface,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (addTo) AddToCollectionDialog(listOf(id)) { addTo = false }
    if (sharing) ShareSheet(card) { sharing = false }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.dialog_delete_note_title)) },
            text = { Text(stringResource(R.string.dialog_delete_note_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    repo.moveToTrash(id)
                    Toast.makeText(ctx, AppLocale.string(ctx, R.string.moved_to_trash), Toast.LENGTH_SHORT).show()
                    nav.pop()
                }) { Text(stringResource(R.string.btn_delete), color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    if (editingTitle) {
        var v by remember { mutableStateOf(card.displayTitle) }
        AlertDialog(
            onDismissRequest = { editingTitle = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.menu_edit_title)) },
            text = {
                OutlinedTextField(
                    value = v,
                    onValueChange = { v = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val changed = v.trim() != card.title.trim()
                    repo.setTitle(id, v.trim()); editingTitle = false
                    if (changed && App.instance.settings.autoAnalyze && card.status !in setOf(Status.NO_KEY, Status.OFF)) {
                        Pipeline.reanalyse(ctx, id, 2500)
                    }
                }) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = { TextButton(onClick = { editingTitle = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

@Composable
private fun CardSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    SectionLabel(title)
    Spacer(Modifier.height(8.dp))
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LocalTones.current.card,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun AnalysisState(card: Card) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val progressMap by Pipeline.progress.collectAsState()
    val prog = progressMap[card.id]
    when (card.status) {
        Status.PENDING, Status.PROCESSING -> Surface(
            shape = RoundedCornerShape(18.dp),
            color = cs.secondaryContainer.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pulse(); Spacer(Modifier.width(10.dp))
                    val msg = when {
                        prog != null && prog.stage == "transcribing" && prog.total > 1 ->
                            stringResource(R.string.meeting_progress_transcribing, prog.done, prog.total)
                        prog != null && prog.stage == "summarising" && prog.total > 1 ->
                            stringResource(R.string.meeting_progress_summarising, prog.done, prog.total)
                        else -> stringResource(R.string.analysis_processing_msg)
                    }
                    Text(
                        msg,
                        color = cs.onSecondaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (card.status == Status.PROCESSING) {
                        Spacer(Modifier.width(8.dp))
                        Pill(stringResource(R.string.btn_stop), { Pipeline.stop(card.id) }, filled = false)
                    }
                }
                if (prog != null && prog.total > 1) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { (prog.done.toFloat() / prog.total.toFloat()).coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    )
                }
            }
        }
        Status.UPDATING -> Surface(
            shape = RoundedCornerShape(18.dp),
            color = cs.secondaryContainer.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Pulse(); Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.analysis_updating_msg),
                    color = cs.onSecondaryContainer,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Status.DONE -> card.error?.let { err ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = cs.errorContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(err, color = cs.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Pill(stringResource(R.string.btn_retry), { Pipeline.reanalyse(ctx, card.id) })
                }
            }
        }
        Status.FAILED, Status.OFFLINE -> Surface(
            shape = RoundedCornerShape(18.dp),
            color = cs.errorContainer.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    if (card.status == Status.OFFLINE) stringResource(R.string.status_waiting_conn)
                    else stringResource(R.string.analysis_failed_title),
                    color = cs.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                )
                card.error?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(10.dp))
                Pill(stringResource(R.string.btn_try_again), { Pipeline.reanalyse(ctx, card.id) })
            }
        }
        Status.NO_KEY, Status.OFF -> Surface(
            shape = RoundedCornerShape(18.dp),
            color = LocalTones.current.card,
            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    if (card.status == Status.NO_KEY) stringResource(R.string.analysis_saved_not_analysed, card.error ?: LocalAi.statusLine)
                    else stringResource(R.string.analysis_auto_off),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Pill(
                    stringResource(R.string.btn_start_ai),
                    { App.instance.repo.setStatus(card.id, Status.PENDING); Pipeline.enqueue(ctx, card.id) },
                    enabled = LocalAi.ready,
                )
            }
        }
    }
}

@Composable
private fun Bullet(s: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(vertical = 3.dp)) {
        Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(cs.primary))
        Spacer(Modifier.width(10.dp))
        Text(s, color = cs.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun NoteEditor(card: Card) {
    var text by remember(card.id) { mutableStateOf(card.note) }
    var dirty by remember(card.id) { mutableStateOf(false) }
    SectionLabel(if (card.type == TYPE_NOTE) stringResource(R.string.section_note_body) else stringResource(R.string.section_your_note))
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; dirty = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = if (card.type == TYPE_NOTE) 160.dp else 80.dp),
        placeholder = { Text(stringResource(R.string.note_add_placeholder)) },
        shape = RoundedCornerShape(18.dp),
    )
    if (dirty) {
        Spacer(Modifier.height(10.dp))
        Row {
            Spacer(Modifier.weight(1f))
            Pill(stringResource(R.string.btn_save_changes), {
                App.instance.repo.setNote(card.id, text)
                dirty = false
                if (card.type == TYPE_NOTE && App.instance.settings.autoAnalyze) {
                    Pipeline.reanalyse(App.instance, card.id, 1500)
                }
            })
        }
    }
}

/** Google Recorder-style Material Design 3 audio player. */
@Composable
private fun Player(path: String, durationMs: Long, marks: List<Long>, onTranscript: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val player = remember(path) { MediaPlayer() }
    var ready by remember(path) { mutableStateOf(false) }
    var playing by remember(path) { mutableStateOf(false) }
    var pos by remember(path) { mutableIntStateOf(0) }
    var total by remember(path) { mutableIntStateOf(durationMs.toInt()) }

    DisposableEffect(path) {
        try {
            player.setDataSource(path)
            player.setOnPreparedListener { ready = true; if (it.duration > 0) total = it.duration }
            player.setOnCompletionListener { playing = false; pos = 0 }
            player.prepareAsync()
        } catch (e: Exception) {
            Toast.makeText(ctx, AppLocale.string(ctx, R.string.err_play_audio), Toast.LENGTH_SHORT).show()
        }
        onDispose { player.release() }
    }
    LaunchedEffect(playing) {
        while (playing) {
            pos = try { player.currentPosition } catch (_: Exception) { 0 }
            delay(200)
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                        .clickable(enabled = ready) {
                            if (playing) { player.pause(); playing = false } else { player.start(); playing = true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (playing) Ico.Pause else Ico.Play, cs.onPrimary, 20.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Slider(
                        value = if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f,
                        onValueChange = { v ->
                            pos = (v * total).toInt()
                            if (ready) player.seekTo(pos)
                        },
                        modifier = Modifier.fillMaxWidth().height(26.dp),
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(durationLabel(pos.toLong()), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text(durationLabel(total.coerceAtLeast(0).toLong()), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.transcript_chevron),
                    color = cs.primary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onTranscript)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            if (marks.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    marks.forEach { m ->
                        Chip("⚑ " + durationLabel(m)) {
                            if (ready) { player.seekTo(m.toInt()); pos = m.toInt() }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(card: Card, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val imgLabel = stringResource(R.string.card_default_image)
    val audLabel = stringResource(R.string.format_audio)
    val formats = buildList {
        if (card.type == TYPE_IMAGE) add("image" to imgLabel)
        if (card.type == TYPE_VOICE) add("image" to audLabel)
        add("pdf" to "PDF")
        add("markdown" to "Markdown")
    }
    var format by remember { mutableStateOf("pdf") }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = cs.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.share_sheet_title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                formats.forEach { (k, label) ->
                    val on = k == format
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (on) cs.secondaryContainer else cs.surfaceContainerHigh,
                        border = if (on) BorderStroke(1.5.dp, cs.primary) else null,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { format = k },
                    ) {
                        Column(
                            Modifier.padding(vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                when (k) {
                                    "image" -> if (card.type == TYPE_VOICE) Ico.Mic else Ico.Image
                                    "pdf" -> Ico.Note
                                    else -> Ico.Edit
                                },
                                if (on) cs.primary else cs.onSurfaceVariant,
                                22.dp,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(label, color = if (on) cs.onSecondaryContainer else cs.onSurface, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Pill(stringResource(R.string.btn_share), { onClose(); Export.shareAs(ctx, card, format) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Pill(stringResource(R.string.btn_save_device), { onClose(); Export.saveAs(ctx, card, format) }, Modifier.fillMaxWidth(), filled = false)
        }
    }
}

@Composable
private fun LinkBlock(card: Card, l: Meta.Link) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val open = {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LocalTones.current.card,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { open() },
    ) {
        Column {
            if (l.ok) l.image?.takeIf { File(it).exists() }?.let {
                CaptureImage(it, 1200, Modifier.fillMaxWidth().heightIn(max = 240.dp), crop = true)
            }
            Column(Modifier.padding(16.dp)) {
                Text(l.site ?: l.host, color = cs.primary, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (l.ok && l.title != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(l.title, color = cs.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Text(l.url, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    l.state == "fetching" -> Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pulse(); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.fetching_preview), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    l.failed -> {
                        Text(l.message ?: stringResource(R.string.preview_unavailable_short), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        if (l.state in setOf("offline", "timeout", "error", "blocked")) {
                            Spacer(Modifier.height(8.dp))
                            Pill(stringResource(R.string.btn_try_again), { LinkPreview.fetchThenAnalyse(ctx, card.id) }, filled = false)
                        }
                    }
                    l.state == "asked" -> {
                        Text(stringResource(R.string.link_consent_msg), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.padding(top = 10.dp)) {
                            Pill(stringResource(R.string.btn_fetch_previews), { App.instance.settings.linkPreviews = "on"; Importer.linkChoice(ctx, card.id, true) })
                            Spacer(Modifier.width(8.dp))
                            Pill(stringResource(R.string.btn_not_now), { App.instance.settings.linkPreviews = "off"; Importer.linkChoice(ctx, card.id, false) }, filled = false)
                        }
                    }
                    l.state == "skipped" || l.state == "new" -> {
                        Text(stringResource(R.string.preview_skipped_msg), color = cs.outline, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        Spacer(Modifier.height(8.dp))
                        Pill(stringResource(R.string.btn_fetch_preview), { LinkPreview.fetchThenAnalyse(ctx, card.id) }, filled = false)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun DocumentText(card: Card) {
    val cs = MaterialTheme.colorScheme
    var shown by remember(card.id) { mutableIntStateOf(1_500) }
    val text = card.note
    SectionLabel(stringResource(R.string.section_doc_text))
    Spacer(Modifier.height(8.dp))
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = LocalTones.current.card,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            SelectionContainer {
                Text(
                    text.take(shown).let { if (text.length > shown) it.trimEnd() + "…" else it },
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (text.length > shown && shown < DOC_TEXT_MAX) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.btn_show_more),
                    color = cs.primary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clickable { shown = minOf(shown * 4, DOC_TEXT_MAX) },
                )
            } else if (text.length > shown) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.doc_truncated_info, shown / 1000, text.length / 1000),
                    color = cs.outline,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    Spacer(Modifier.height(18.dp))
}

private const val DOC_TEXT_MAX = 24_000

internal fun detailEmoji(label: String): String? {
    val l = label.lowercase()
    val table = listOf(
        listOf("taken", "date", "day", "deadline", "due", "data", "termin", "wykonano", "datum", "fecha", "дата", "знято") to "📅",
        listOf("time", "duration", "timeframe", "hour", "czas", "godzina", "uhrzeit", "hora", "heure", "час") to "⏰",
        listOf("location", "place", "address", "venue", "city", "area", "miejsce", "lokalizacja", "adres", "miasto", "ort", "standort", "lugar", "ubicación", "lieu", "position", "місце", "локація") to "📍",
        listOf("price", "cost", "amount", "total", "budget", "fee", "paid", "cena", "kwota", "koszt", "budżet", "betrag", "importe", "montant", "сума") to "💰",
        listOf("people", "person", "attendee", "participant", "organizer", "organiser", "author", "speaker", "name", "osoba", "osoby", "autor", "uczestnicy", "personen", "personas", "personnes", "auteur", "особи", "автор") to "👤",
        listOf("phone", "contact", "mobile", "telefon", "kontakt", "numer", "teléfono", "téléphone", "телефон") to "📞",
        listOf("email", "mail", "e-mail") to "✉️",
        listOf("link", "website", "url", "site", "witryna", "strona", "enlace", "sitio", "lien", "посилання", "сайт") to "🔗",
        listOf("camera", "aparat", "kamera", "cámara", "appareil", "камера") to "📷",
        listOf("file", "document", "pages", "page", "slides", "sheets", "plik", "dokument", "strony", "slajdy", "arkusze", "datei", "seiten", "folien", "archivo", "páginas", "fichier", "файл", "сторінки", "слайди", "аркуші") to "📄",
        listOf("object", "item", "product", "obiekt", "obiekty", "przedmiot", "produkt", "objekte", "objetos", "objets", "об'єкти") to "🧩",
        listOf("event", "meeting", "wydarzenie", "spotkanie", "termin", "evento", "événement", "подія") to "🗓️",
        listOf("flight", "train", "bus", "travel", "trip", "lot", "pociąg", "podróż") to "✈️",
        listOf("code", "pnr", "booking", "order", "ticket", "reference", "id", "kod", "rezerwacja", "zamówienie", "bilet", "código", "код") to "🔖",
        listOf("text", "texts", "sign", "tekst", "napis", "texto", "texte", "текст") to "🔤",
        listOf("topic", "topics", "subject", "activity", "activities", "category", "temat", "tematy", "kategoria") to "🏷️",
    )
    return table.firstOrNull { (keys, _) -> keys.any { k -> l == k || l == k + "s" || l.split(' ', '_', '-').contains(k) } }?.second
}
