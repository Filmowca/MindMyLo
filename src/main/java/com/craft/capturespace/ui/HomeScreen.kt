@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.craft.capturespace.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.Limits
import com.craft.capturespace.ai.Pipeline
import com.craft.capturespace.ai.Similarity
import com.craft.capturespace.capture.CaptureActivity
import com.craft.capturespace.data.Card
import com.craft.capturespace.data.PlanItem
import com.craft.capturespace.data.Reminders
import com.craft.capturespace.data.TYPE_IMAGE
import com.craft.capturespace.data.TYPE_NOTE
import com.craft.capturespace.data.TYPE_VOICE
import com.craft.capturespace.data.UpdateChecker
import com.craft.capturespace.shortcuts.Haptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

@Composable
fun HomeScreen(nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    androidx.activity.compose.BackHandler(enabled = nav.homeTab != 0) { nav.homeTab = 0 }

    Scaffold(
        containerColor = cs.background,
        topBar = {
            GoogleSearchTopBar(
                onSearch = { Haptics.tap(ctx); nav.push(Screen.Search) },
                onSettings = { Haptics.tap(ctx); nav.push(Screen.Settings) },
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = cs.surfaceContainer,
                tonalElevation = 3.dp,
            ) {
                val tabs = listOf(
                    Triple(0, stringResource(R.string.nav_notes), Ico.Note),
                    Triple(1, stringResource(R.string.nav_overview), Ico.Sparkle),
                    Triple(2, stringResource(R.string.nav_collections), Ico.Folder),
                    Triple(3, stringResource(R.string.nav_tasks), Ico.Check),
                )
                tabs.forEach { (idx, label, ico) ->
                    val selected = nav.homeTab == idx
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (nav.homeTab != idx) Haptics.tap(ctx)
                            nav.homeTab = idx
                        },
                        icon = {
                            Icon(
                                ico,
                                tint = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant,
                                size = 22.dp,
                            )
                        },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (nav.homeTab == 0 || nav.homeTab == 1) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Tryb długiego spotkania w tle (Pauza/Wznów + Protokół Map-Reduce)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.tertiaryContainer,
                        tonalElevation = 3.dp,
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                Haptics.tap(ctx)
                                ctx.startActivity(
                                    Intent(ctx, CaptureActivity::class.java)
                                        .setAction(CaptureActivity.ACTION)
                                        .putExtra("mode", "meeting"),
                                )
                            },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Ico.Mic, cs.onTertiaryContainer, 17.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.fab_meeting),
                                color = cs.onTertiaryContainer,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    // Dodatkowy przycisk szybkiego dodawania (notatka tekstowa, zdjęcie, zrzut ekranu)
                    SmallFloatingActionButton(
                        onClick = {
                            Haptics.tap(ctx)
                            ctx.startActivity(
                                Intent(ctx, CaptureActivity::class.java)
                                    .setAction(CaptureActivity.ACTION)
                                    .putExtra("mode", "menu")
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        containerColor = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer,
                    ) {
                        Icon(Ico.Plus, cs.onSecondaryContainer, 20.dp)
                    }
                    // Główny przycisk nagrywania w stylu Dyktafonu Google / Google Keep
                    ExtendedFloatingActionButton(
                        onClick = {
                            Haptics.tap(ctx)
                            ctx.startActivity(
                                Intent(ctx, CaptureActivity::class.java)
                                    .setAction(CaptureActivity.ACTION)
                                    .putExtra("mode", "voice")
                            )
                        },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary,
                        icon = { Icon(Ico.Mic, cs.onPrimary, 22.dp) },
                        text = { Text(stringResource(R.string.fab_record), style = MaterialTheme.typography.labelLarge) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize().padding(innerPadding)) {
            when (nav.homeTab) {
                0 -> Centered(760) { NotesStreamTab(nav) }
                1 -> Centered(920) { ForYouTab(nav) }
                2 -> Centered(920) { CollectionsTab(nav) }
                else -> Centered(760) { TasksTab() }
            }
        }
    }
}

/** Górny pasek wyszukiwania i ustawień w stylu Google Keep / Dyktafonu Google. */
@Composable
private fun GoogleSearchTopBar(onSearch: () -> Unit, onSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(28.dp))
                .clickable(onClick = onSearch),
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ico.Search, cs.onSurfaceVariant, 20.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.search_bar_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.IconButton(
                    onClick = onSettings,
                    modifier = Modifier.size(40.dp),
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.settings_title),
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Chronologiczny strumień notatek i nagrań z datą/godziną, odhaczaniem zadań i szybkim usuwaniem. */
@Composable
private fun NotesStreamTab(nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    val settings = App.instance.settings
    var filter by rememberSaveable { mutableStateOf("all") }
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    val cards by repoState { it.cards() }
    val activeTasks by repoState { it.items("task") }
    val allSuggested by repoState { it.suggestedItems() }
    val suggestedTasks = remember(allSuggested) { allSuggested.orEmpty().filter { item -> item.kind == "task" } }
    val selected = remember { mutableStateListOf<Long>() }
    var addTo by remember { mutableStateOf<List<Long>?>(null) }
    var calDismissTick by remember { mutableIntStateOf(0) }
    var updateUrl by remember { mutableStateOf(settings.cachedUpdateUrl) }
    var updateLabel by remember { mutableStateOf(settings.cachedUpdateLabel) }
    var dismissedUpdate by remember { mutableStateOf(settings.dismissedUpdateLabel) }

    LaunchedEffect(Unit) {
        UpdateChecker.silentCheckIfDue(ctx)
        updateUrl = settings.cachedUpdateUrl
        updateLabel = settings.cachedUpdateLabel
        dismissedUpdate = settings.dismissedUpdateLabel
    }

    val list = cards ?: return
    val availableTags = remember(list) {
        list.flatMap { it.tags }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(18)
    }
    LaunchedEffect(availableTags) {
        if (selectedTag != null && availableTags.none { it.equals(selectedTag, ignoreCase = true) }) {
            selectedTag = null
        }
    }

    val tasksByCard = remember(activeTasks, suggestedTasks) {
        (activeTasks.orEmpty() + suggestedTasks)
            .filter { it.cardId != null }
            .distinctBy { it.id }
            .groupBy { it.cardId!! }
    }
    val byType = when (filter) {
        "voice" -> list.filter { it.type == TYPE_VOICE }
        "note" -> list.filter { it.type == TYPE_NOTE }
        "image" -> list.filter { it.type == TYPE_IMAGE }
        else -> list
    }
    val shown = if (selectedTag == null) byType else byType.filter { c ->
        c.tags.any { it.equals(selectedTag, ignoreCase = true) }
    }
    val suggestion = list.firstOrNull { it.suggestion != null }
    val pendingCalendarItem = remember(allSuggested, calDismissTick, settings.calendarPrompt) {
        if (!settings.calendarPrompt) null
        else allSuggested.orEmpty().firstOrNull { !settings.isCalendarPromptDismissed(it.id) }
    }

    Column(Modifier.fillMaxSize()) {
        if (selected.isNotEmpty()) {
            Surface(
                color = cs.secondaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(Ico.Close, { selected.clear() }, tint = cs.onSecondaryContainer, description = stringResource(R.string.btn_cancel))
                    Text(
                        stringResource(R.string.selection_count, selected.size),
                        color = cs.onSecondaryContainer,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(Ico.Folder, { addTo = selected.toList() }, tint = cs.onSecondaryContainer, description = stringResource(R.string.dialog_add_collection_title))
                    IconButton(
                        Ico.Trash,
                        {
                            selected.forEach { repo.moveToTrash(it) }
                            Toast.makeText(ctx, AppLocale.string(ctx, R.string.moved_to_trash), Toast.LENGTH_SHORT).show()
                            selected.clear()
                        },
                        tint = cs.error,
                        description = stringResource(R.string.btn_delete),
                    )
                }
            }
        } else if (list.isNotEmpty()) {
            if (settings.showFilters) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(stringResource(R.string.filter_all), filter == "all") { filter = "all" }
                    Chip(stringResource(R.string.filter_voice), filter == "voice") { filter = "voice" }
                    Chip(stringResource(R.string.filter_notes), filter == "note") { filter = "note" }
                    Chip(stringResource(R.string.filter_images), filter == "image") { filter = "image" }
                }
            }
            if (availableTags.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    availableTags.forEach { tag ->
                        val active = selectedTag?.equals(tag, ignoreCase = true) == true
                        FilterChip(
                            selected = active,
                            onClick = {
                                Haptics.tap(ctx)
                                selectedTag = if (active) null else tag
                            },
                            label = { Text("#$tag", style = MaterialTheme.typography.labelMedium) },
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
            }
        }

        if (list.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.empty_notes_title),
                message = stringResource(R.string.empty_notes_msg),
                icon = Ico.Mic,
                modifier = Modifier.padding(top = 56.dp),
            )
            return@Column
        }

        if (shown.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.empty_filter_title),
                message = stringResource(R.string.empty_filter_msg),
                icon = Ico.Note,
                modifier = Modifier.padding(top = 48.dp),
            )
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (updateUrl.isNotBlank() && updateLabel.isNotBlank() && updateLabel != dismissedUpdate) {
                item(key = "github_update_banner") {
                    UpdateAvailableBanner(
                        versionLabel = updateLabel,
                        onDownload = {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        onDismiss = {
                            settings.dismissedUpdateLabel = updateLabel
                            dismissedUpdate = updateLabel
                        },
                    )
                }
            }
            if (pendingCalendarItem != null) {
                item(key = "cal_prompt_${pendingCalendarItem.id}") {
                    CalendarPromptBanner(
                        item = pendingCalendarItem,
                        onAdd = {
                            settings.dismissCalendarPrompt(pendingCalendarItem.id)
                            calDismissTick++
                            repo.confirmItem(pendingCalendarItem.id)?.let { confirmed -> Reminders.schedule(ctx, confirmed) }
                            val srcCard = pendingCalendarItem.cardId?.let { cid -> list.firstOrNull { it.id == cid } ?: repo.card(cid) }
                            addToCalendar(ctx, pendingCalendarItem, srcCard)
                        },
                        onSkip = {
                            settings.dismissCalendarPrompt(pendingCalendarItem.id)
                            calDismissTick++
                        },
                    )
                }
            }
            if (suggestion != null && filter == "all" && selectedTag == null) {
                item(key = "suggestion") { SuggestionBanner(suggestion, nav) }
            }
            items(shown, key = { it.id }) { c ->
                CaptureCard(
                    card = c,
                    selected = c.id in selected,
                    onClick = {
                        if (selected.isNotEmpty()) {
                            if (c.id in selected) selected.remove(c.id) else selected.add(c.id)
                        } else {
                            nav.push(Screen.Detail(c.id))
                        }
                    },
                    onLongClick = {
                        if (c.id in selected) selected.remove(c.id) else selected.add(c.id)
                    },
                    tasks = tasksByCard[c.id].orEmpty(),
                    onToggleTask = { task ->
                        val nextDone = !task.done
                        val updated = task.copy(done = nextDone, suggested = false)
                        repo.updateItem(updated)
                        if (nextDone) Reminders.cancel(ctx, updated.id) else Reminders.schedule(ctx, updated)
                    },
                    onDelete = {
                        repo.moveToTrash(c.id)
                        Toast.makeText(ctx, AppLocale.string(ctx, R.string.moved_to_trash), Toast.LENGTH_SHORT).show()
                    },
                    onTagClick = { clickedTag ->
                        selectedTag = if (selectedTag?.equals(clickedTag, ignoreCase = true) == true) null else clickedTag
                    },
                )
            }
        }
    }

    addTo?.let { ids ->
        AddToCollectionDialog(ids, onDone = { addTo = null; selected.clear() })
    }
}

@Composable
private fun SuggestionBanner(card: Card, nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val s = card.suggestion ?: return
    val repo = App.instance.repo
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cs.secondaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ico.Sparkle, cs.primary, 18.dp)
                Spacer(Modifier.width(8.dp))
                SectionLabel(stringResource(R.string.suggestion_header))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (s.kind == "add") stringResource(R.string.suggestion_add_to, card.displayTitle, s.name)
                else stringResource(R.string.suggestion_create, s.name),
                color = cs.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.btn_confirm), {
                    if (s.kind == "add") repo.addToCollection(card.id, s.collectionId)
                    else {
                        val id = repo.createCollection(s.name)
                        if (id > 0) {
                            repo.addToCollection(card.id, id)
                            card.embedding?.let { e ->
                                repo.embeddings()
                                    .filter { it.first != card.id && Similarity.cosine(e, it.second) >= Limits.SUGGEST_CREATE_MIN }
                                    .forEach { repo.addToCollection(it.first, id) }
                            }
                        }
                    }
                    repo.setSuggestion(card.id, null)
                })
                Pill(stringResource(R.string.btn_review), { nav.push(Screen.Detail(card.id)) }, filled = false)
                Pill(stringResource(R.string.btn_dismiss), { repo.setSuggestion(card.id, null) }, filled = false)
            }
        }
    }
}

@Composable
fun AddToCollectionDialog(cardIds: List<Long>, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    val cols by repoState { it.collections() }
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDone,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.dialog_add_collection_title)) },
        text = {
            Column {
                (cols ?: emptyList()).forEach { c ->
                    Text(
                        c.name,
                        color = cs.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                cardIds.forEach { repo.addToCollection(it, c.id) }
                                cardIds.forEach { repo.setSuggestion(it, null) }
                                onDone()
                            }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it; error = null },
                    placeholder = { Text(stringResource(R.string.dialog_new_collection_hint)) },
                    singleLine = true,
                    isError = error != null,
                    shape = RoundedCornerShape(14.dp),
                )
                error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val id = repo.createCollection(newName)
                    if (id < 0) {
                        error = AppLocale.string(ctx, R.string.err_collection_exists)
                        return@TextButton
                    }
                    cardIds.forEach { repo.addToCollection(it, id) }
                    onDone()
                },
                enabled = newName.isNotBlank(),
            ) { Text(stringResource(R.string.btn_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.btn_cancel)) }
        },
    )
}

// ---------- Kolekcje ----------

@Composable
private fun CollectionsTab(nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val cols by repoState { it.collections() }
    var creating by remember { mutableStateOf(false) }
    val list = cols ?: return
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(gridColumns()),
        contentPadding = PaddingValues(16.dp),
        verticalItemSpacing = 12.dp,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "new") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainerLow,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(20.dp)).clickable { creating = true },
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Ico.Plus, cs.primary, 26.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.collections_create_btn), color = cs.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        items(list, key = { it.id }) { c ->
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = LocalTones.current.card,
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { nav.push(Screen.Collection(c.id)) },
            ) {
                Column {
                    if (c.coverFile != null) {
                        CaptureImage(c.coverFile, 400, Modifier.fillMaxWidth().height(110.dp))
                    } else {
                        Box(
                            Modifier.fillMaxWidth().height(110.dp).background(cs.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Ico.Folder, cs.primary, 30.dp) }
                    }
                    Column(Modifier.padding(14.dp)) {
                        Text(c.name, color = cs.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(plCapturesCount(c.count), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (list.isEmpty()) {
            item(span = StaggeredGridItemSpan.FullLine, key = "empty") {
                EmptyState(
                    title = stringResource(R.string.empty_collections_title),
                    message = stringResource(R.string.empty_collections_msg),
                    icon = Ico.Folder,
                )
            }
        }
    }
    if (creating) CreateCollectionDialog(onDone = { id -> creating = false; if (id != null) nav.push(Screen.Collection(id)) })
}

internal fun plCapturesCount(n: Int): String {
    if (AppLocale.activeCode() != "pl") {
        return if (n == 1) AppLocale.stringOrFallback(R.string.captures_count_one, "1 note")
        else AppLocale.stringOrFallback(R.string.captures_count_fmt, "$n notes", n)
    }
    val mod10 = n % 10
    val mod100 = n % 100
    val word = when {
        n == 1 -> "notatka"
        mod10 in 2..4 && mod100 !in 12..14 -> "notatki"
        else -> "notatek"
    }
    return "$n $word"
}

@Composable
fun CreateCollectionDialog(onDone: (Long?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<Card>?>(null) }
    var searching by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<Long>() }
    LaunchedEffect(searching) {
        if (!searching) return@LaunchedEffect
        try {
            val r = withContext(Dispatchers.IO) { Pipeline.smartCollection(name) }
            candidates = r; picked.clear(); picked.addAll(r.map { it.id })
            if (r.isEmpty()) error = AppLocale.string(ctx, R.string.err_no_related)
        } catch (e: com.craft.capturespace.ai.AiException) {
            error = e.userMessage; candidates = emptyList()
        }
        searching = false
    }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.dialog_create_collection_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null; candidates = null },
                    placeholder = { Text(stringResource(R.string.dialog_collection_name_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(8.dp))
                if (searching) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pulse(); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.searching_related), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
                error?.let { Text(it, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                candidates?.takeIf { it.isNotEmpty() }?.let { list ->
                    Spacer(Modifier.height(6.dp))
                    SectionLabel(stringResource(R.string.related_captures_label))
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(list, key = { it.id }) { c ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { if (c.id in picked) picked.remove(c.id) else picked.add(c.id) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(c.id in picked, { if (it) picked.add(c.id) else picked.remove(c.id) })
                                Text(c.displayTitle, color = cs.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (candidates == null) {
                    TextButton(onClick = { searching = true }, enabled = name.isNotBlank() && !searching) {
                        Text(stringResource(R.string.btn_find_related))
                    }
                }
                TextButton(
                    onClick = {
                        val id = repo.createCollection(name)
                        if (id < 0) {
                            error = AppLocale.string(ctx, R.string.err_collection_exists)
                            return@TextButton
                        }
                        picked.forEach { repo.addToCollection(it, id) }
                        onDone(id)
                    },
                    enabled = name.isNotBlank(),
                ) { Text(stringResource(R.string.btn_create)) }
            }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

// ---------- Zadania, przypomnienia i wydarzenia ----------

@Composable
private fun TasksTab() {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    val items by repoState { it.items() }
    val suggested by repoState { it.suggestedItems() }
    var editing by remember { mutableStateOf<PlanItem?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }

    val all = items ?: return
    val proposed = suggested.orEmpty()
    val now = System.currentTimeMillis()
    val events = all.filter { it.kind == "event" && !it.done && (it.end ?: it.start ?: now) >= startOfToday() }
    val tasks = all.filter { it.kind == "task" && !it.done }
    val doneOrPast = all.filter { it.done || (it.kind == "event" && (it.end ?: it.start ?: now) < startOfToday()) }
    val todayEnd = startOfToday() + 86_400_000L
    val eToday = events.count { (it.start ?: 0) < todayEnd }
    val tToday = tasks.count { it.start != null && it.start < todayEnd }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            val e = plEventsCount(eToday); val k = plTasksCount(tToday)
            Text(
                when {
                    eToday > 0 && tToday > 0 -> stringResource(R.string.tasks_today_both, e, k)
                    eToday > 0 -> stringResource(R.string.tasks_today_one, e)
                    tToday > 0 -> stringResource(R.string.tasks_today_one, k)
                    else -> stringResource(R.string.tasks_today_none)
                },
                style = MaterialTheme.typography.headlineSmall,
                color = cs.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.tasks_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(stringResource(R.string.btn_add_task), { editing = PlanItem(0, null, "task", "", null, null, false, "", false, now) })
                Pill(stringResource(R.string.btn_add_event), { editing = PlanItem(0, null, "event", "", roundUpHour(), null, false, "", false, now) }, filled = false)
            }
        }

        if (proposed.isNotEmpty()) {
            item {
                Spacer(Modifier.height(6.dp))
                SectionLabel(stringResource(R.string.section_proposed_tasks, proposed.size))
            }
            items(proposed, key = { "s${it.id}" }) { item ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.secondaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.25f)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.kind == "task") {
                            Checkbox(
                                checked = item.done,
                                onCheckedChange = { checked ->
                                    Haptics.tap(ctx)
                                    val updated = item.copy(done = checked, suggested = false)
                                    repo.updateItem(updated)
                                    if (checked) Reminders.cancel(ctx, updated.id) else Reminders.schedule(ctx, updated)
                                },
                            )
                        } else {
                            Box(Modifier.padding(12.dp).size(10.dp).clip(CircleShape).background(cs.primary))
                        }
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(item.title, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (item.kind == "event") stringResource(R.string.kind_event_prefix) else stringResource(R.string.kind_reminder_prefix)) + whenLabel(ctx, item),
                                color = cs.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Pill(stringResource(R.string.btn_add), {
                            repo.confirmItem(item.id)?.let { confirmed -> Reminders.schedule(ctx, confirmed) }
                        }, filled = false)
                        IconButton(Ico.Trash, { repo.deleteItem(item.id) }, tint = cs.outline, description = stringResource(R.string.btn_dismiss))
                    }
                }
            }
        }

        item { Spacer(Modifier.height(6.dp)); SectionLabel(stringResource(R.string.section_todo)) }
        if (tasks.isEmpty()) {
            item {
                Text(stringResource(R.string.empty_tasks), color = cs.outline, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        items(tasks, key = { "t${it.id}" }) { ItemRow(it, onEdit = { editing = it }) }

        item { Spacer(Modifier.height(6.dp)); SectionLabel(stringResource(R.string.section_events)) }
        if (events.isEmpty()) {
            item {
                Text(stringResource(R.string.empty_events), color = cs.outline, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
        items(events, key = { "e${it.id}" }) { ItemRow(it, onEdit = { editing = it }) }

        if (doneOrPast.isNotEmpty()) {
            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (showDone) stringResource(R.string.hide_completed) else stringResource(R.string.show_completed, doneOrPast.size),
                    color = cs.primary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { showDone = !showDone }.padding(vertical = 8.dp, horizontal = 4.dp),
                )
            }
            if (showDone) items(doneOrPast, key = { "d${it.id}" }) { ItemRow(it, onEdit = { editing = it }) }
        }
    }
    editing?.let { ItemEditor(it, onDone = { editing = null }) }
}

internal fun plTasksCount(n: Int): String {
    if (AppLocale.activeCode() != "pl") {
        return if (n == 1) AppLocale.stringOrFallback(R.string.tasks_count_one, "1 task")
        else AppLocale.stringOrFallback(R.string.tasks_count_many, "$n tasks", n)
    }
    val mod10 = n % 10; val mod100 = n % 100
    val w = when {
        n == 1 -> "zadanie"
        mod10 in 2..4 && mod100 !in 12..14 -> "zadania"
        else -> "zadań"
    }
    return "$n $w"
}

internal fun plEventsCount(n: Int): String {
    if (AppLocale.activeCode() != "pl") {
        return if (n == 1) AppLocale.stringOrFallback(R.string.events_count_one, "1 event")
        else AppLocale.stringOrFallback(R.string.events_count_many, "$n events", n)
    }
    val mod10 = n % 10; val mod100 = n % 100
    val w = when {
        n == 1 -> "wydarzenie"
        mod10 in 2..4 && mod100 !in 12..14 -> "wydarzenia"
        else -> "wydarzeń"
    }
    return "$n $w"
}

fun startOfToday(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun roundUpHour(): Long = Calendar.getInstance().apply {
    add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Localized due label: "In 12 min", "Overdue 5 min", "Today, 14:00", "Tomorrow, 10:00"… */
fun whenLabel(ctx: Context, item: PlanItem): String {
    val s = item.start ?: return AppLocale.string(ctx, R.string.when_unspecified)
    val now = System.currentTimeMillis()
    val diff = s - now
    val time = DateFormat.getTimeFormat(ctx).format(Date(s))
    val day = startOfToday()
    return when {
        !item.allDay && diff in 0 until 3_600_000L -> AppLocale.string(ctx, R.string.when_in_min, (diff / 60_000 + 1).toInt())
        !item.allDay && diff in -3_600_000L until 0 && !item.done -> AppLocale.string(ctx, R.string.when_overdue_min, (-diff / 60_000).toInt())
        s in day until day + 86_400_000L -> if (item.allDay) AppLocale.string(ctx, R.string.when_today_all_day) else AppLocale.string(ctx, R.string.when_today_time, time)
        s in day + 86_400_000L until day + 2 * 86_400_000L -> if (item.allDay) AppLocale.string(ctx, R.string.when_tomorrow_all_day) else AppLocale.string(ctx, R.string.when_tomorrow_time, time)
        s in day - 86_400_000L until day -> if (item.allDay) AppLocale.string(ctx, R.string.when_yesterday) else AppLocale.string(ctx, R.string.when_yesterday_time, time)
        else -> DateFormat.getMediumDateFormat(ctx).format(Date(s)) + if (item.allDay) "" else ", $time"
    }
}

@Composable
private fun ItemRow(item: PlanItem, onEdit: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    var menu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = LocalTones.current.card,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onEdit),
    ) {
        Row(
            Modifier.padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.kind == "task") {
                Checkbox(
                    checked = item.done,
                    onCheckedChange = {
                        Haptics.tap(ctx)
                        val updated = item.copy(done = it, suggested = false)
                        repo.updateItem(updated)
                        if (it) Reminders.cancel(ctx, item.id) else Reminders.schedule(ctx, updated)
                    },
                )
            } else {
                Box(
                    Modifier
                        .padding(14.dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (item.done) cs.outline else cs.primary)
                )
            }
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    item.title,
                    color = if (item.done) cs.outline else cs.onSurface,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(whenLabel(ctx, item), item.location).filter { it.isNotBlank() }.joinToString(" · "),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(
                Ico.Trash,
                {
                    Reminders.cancel(ctx, item.id)
                    repo.deleteItem(item.id)
                },
                tint = cs.outline,
                description = stringResource(R.string.btn_delete),
            )
            Box {
                IconButton(Ico.More, { menu = true }, description = stringResource(R.string.btn_more))
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (item.kind == "task") stringResource(R.string.menu_convert_to_event) else stringResource(R.string.menu_convert_to_task)) },
                        onClick = {
                            menu = false
                            val conv = item.copy(
                                kind = if (item.kind == "task") "event" else "task",
                                start = item.start ?: if (item.kind == "task") roundUpHour() else null,
                            )
                            repo.updateItem(conv); Reminders.schedule(ctx, conv)
                        },
                    )
                    if (item.kind == "task") {
                        DropdownMenuItem(
                            text = { Text(if (item.done) stringResource(R.string.menu_mark_undone) else stringResource(R.string.menu_mark_done)) },
                            onClick = {
                                menu = false
                                val next = item.copy(done = !item.done, suggested = false)
                                repo.updateItem(next)
                                if (next.done) Reminders.cancel(ctx, item.id) else Reminders.schedule(ctx, next)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_add_calendar)) },
                        onClick = { menu = false; addToCalendar(ctx, item) },
                    )
                    item.cardId?.let { cid ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_open_source)) },
                            onClick = {
                                menu = false
                                ctx.startActivity(Intent(ctx, MainActivity::class.java).putExtra("card", cid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.btn_delete), color = cs.error) },
                        onClick = {
                            menu = false; Reminders.cancel(ctx, item.id); repo.deleteItem(item.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun CalendarPromptBanner(
    item: PlanItem,
    onAdd: () -> Unit,
    onSkip: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cs.primaryContainer.copy(alpha = 0.60f),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ico.Calendar, cs.primary, 19.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.calendar_prompt_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                item.title + (item.start?.let { " · " + whenLabel(ctx, item) } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(stringResource(R.string.menu_add_calendar), onAdd)
                Pill(stringResource(R.string.btn_skip), onSkip, filled = false)
            }
        }
    }
}

@Composable
private fun UpdateAvailableBanner(
    versionLabel: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cs.tertiaryContainer.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ico.Sparkle, cs.onTertiaryContainer, 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.update_available_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onTertiaryContainer,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(Ico.Close, onDismiss, tint = cs.onTertiaryContainer, description = stringResource(R.string.btn_dismiss))
            }
            Text(
                stringResource(R.string.update_available_msg, versionLabel),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onTertiaryContainer,
            )
            Spacer(Modifier.height(10.dp))
            Pill(stringResource(R.string.btn_download_update), onDownload)
        }
    }
}

fun addToCalendar(ctx: Context, item: PlanItem, sourceCard: Card? = null) {
    val card = sourceCard ?: item.cardId?.let { cid -> runCatching { App.instance.repo.card(cid) }.getOrNull() }
    val desc = buildString {
        card?.displayTitle?.takeIf { it.isNotBlank() && it != item.title }?.let { append(it) }
        card?.summary?.takeIf { it.isNotBlank() }?.let {
            if (isNotEmpty()) append("\n\n")
            append(it)
        }
    }.trim()

    val i = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, item.title)
    if (desc.isNotBlank()) {
        i.putExtra(CalendarContract.Events.DESCRIPTION, desc)
    }
    if (item.location.isNotBlank()) {
        i.putExtra(CalendarContract.Events.EVENT_LOCATION, item.location)
    }
    if (item.start != null) {
        i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, item.allDay)
        i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, item.start)
        val endMs = item.end ?: if (item.allDay) item.start + 86_400_000L else item.start + 3_600_000L
        i.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
    }
    try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toast.makeText(ctx, AppLocale.string(ctx, R.string.err_no_calendar), Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ItemEditor(item: PlanItem, onDone: () -> Unit) {
    ItemEditorBody(item, onDone)
}

private fun dayWord(ms: Long): String? {
    val d = (ms - startOfToday()).let { if (it < 0) -1 else it / 86_400_000L }
    return when (d) {
        0L -> AppLocale.stringOrFallback(R.string.day_today, "Today")
        1L -> AppLocale.stringOrFallback(R.string.day_tomorrow, "Tomorrow")
        else -> null
    }
}

@Composable
private fun TimeDateRow(label: String, value: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(6.dp))
            Text("›", color = cs.onSurfaceVariant, fontSize = 18.sp)
        }
    }
}

@Composable
private fun ItemEditorBody(item: PlanItem, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val repo = App.instance.repo
    var title by remember { mutableStateOf(item.title) }
    var start by remember { mutableStateOf(item.start) }
    var end by remember { mutableStateOf(item.end) }
    var allDay by remember { mutableStateOf(item.allDay) }
    var location by remember { mutableStateOf(item.location) }
    var error by remember { mutableStateOf<String?>(null) }

    fun pick(initial: Long?, set: (Long?) -> Unit) {
        val c = Calendar.getInstance().apply { timeInMillis = initial ?: roundUpHour() }
        android.app.DatePickerDialog(ctx, { _, y, m, d ->
            c.set(y, m, d)
            if (allDay) { c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); set(c.timeInMillis) }
            else android.app.TimePickerDialog(ctx, { _, h, min ->
                c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, min); c.set(Calendar.SECOND, 0); set(c.timeInMillis)
            }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), DateFormat.is24HourFormat(ctx)).show()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }

    fun fmt(ms: Long?) = ms?.let {
        DateFormat.getMediumDateFormat(ctx).format(Date(it)) + if (allDay) "" else " " + DateFormat.getTimeFormat(ctx).format(Date(it))
    } ?: AppLocale.string(ctx, R.string.editor_pick_time)

    AlertDialog(
        onDismissRequest = onDone,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                if (item.id == 0L) (if (item.kind == "task") stringResource(R.string.btn_add_task) else stringResource(R.string.btn_add_event))
                else stringResource(R.string.btn_edit)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text(stringResource(R.string.editor_name_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (item.kind == "task") stringResource(R.string.editor_due_time) else stringResource(R.string.editor_event_time),
                        color = cs.onSurface,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (start != null) {
                        Text(
                            stringResource(R.string.btn_clear),
                            color = cs.primary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clickable { start = null; end = null }.padding(6.dp),
                        )
                    }
                }
                val base = Calendar.getInstance().apply { timeInMillis = start ?: roundUpHour() }
                if (!allDay) {
                    TimeDateRow(stringResource(R.string.editor_time), start?.let { DateFormat.getTimeFormat(ctx).format(Date(it)) } ?: stringResource(R.string.editor_not_set)) {
                        android.app.TimePickerDialog(ctx, { _, h, min ->
                            base.set(Calendar.HOUR_OF_DAY, h); base.set(Calendar.MINUTE, min); base.set(Calendar.SECOND, 0); start = base.timeInMillis
                        }, base.get(Calendar.HOUR_OF_DAY), base.get(Calendar.MINUTE), DateFormat.is24HourFormat(ctx)).show()
                    }
                }
                TimeDateRow(stringResource(R.string.editor_date), start?.let { dayWord(it) ?: DateFormat.getMediumDateFormat(ctx).format(Date(it)) } ?: stringResource(R.string.editor_not_set)) {
                    android.app.DatePickerDialog(ctx, { _, y, m, d -> base.set(y, m, d); start = base.timeInMillis },
                        base.get(Calendar.YEAR), base.get(Calendar.MONTH), base.get(Calendar.DAY_OF_MONTH)).show()
                }
                if (item.kind == "event") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.editor_end), color = cs.onSurfaceVariant, modifier = Modifier.width(64.dp))
                        Text(
                            if (end == null) stringResource(R.string.editor_not_set) else fmt(end),
                            color = cs.primary,
                            modifier = Modifier.clickable { pick(end ?: start) { end = it } }.padding(8.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.editor_all_day), color = cs.onSurface, modifier = Modifier.weight(1f))
                        Switch(allDay, { allDay = it })
                    }
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        placeholder = { Text(stringResource(R.string.editor_location_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.isBlank()) { error = AppLocale.string(ctx, R.string.err_enter_name); return@TextButton }
                val s = start; val e = end
                if (s != null && e != null && e <= s) { error = AppLocale.string(ctx, R.string.err_end_before_start); return@TextButton }
                val saved = if (item.id == 0L) {
                    val id = repo.addItem(item.kind, title, s, e, allDay, location)
                    repo.item(id)
                } else {
                    item.copy(title = title.trim(), start = s, end = e, allDay = allDay, location = location.trim()).also { repo.updateItem(it) }
                }
                saved?.let { Reminders.schedule(ctx, it) }
                onDone()
            }) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.btn_cancel)) } },
    )
}
