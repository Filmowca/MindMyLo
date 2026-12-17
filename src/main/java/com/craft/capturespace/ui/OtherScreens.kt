package com.craft.capturespace.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.Pipeline
import com.craft.capturespace.ai.TextSearch
import com.craft.capturespace.data.PlanItem
import com.craft.capturespace.data.Reminders
import com.craft.capturespace.data.TRASH_DAYS
import com.craft.capturespace.shortcuts.Haptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun TopBar(title: String, nav: Nav, actions: @Composable RowScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Ico.Back, { nav.pop() }, tint = cs.onSurface, description = stringResource(R.string.btn_back))
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            color = cs.onSurface,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

// ---------- Search & AI Questions ----------

@Composable
fun SearchScreen(nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val repo = App.instance.repo
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Pipeline.SearchResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var tasks by remember { mutableStateOf<List<PlanItem>>(emptyList()) }
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { delay(150); fr.requestFocus() }
    LaunchedEffect(submitted) {
        if (submitted.isBlank()) return@LaunchedEffect
        busy = true
        result = withContext(Dispatchers.IO) { Pipeline.search(submitted) }
        val taskFieldName = AppLocale.string(ctx, R.string.nav_tasks)
        tasks = withContext(Dispatchers.IO) {
            (repo.items() + repo.suggestedItems()).distinctBy { it.id }.filter {
                !it.done && TextSearch.match(submitted, listOf(TextSearch.Field(taskFieldName, it.title, 1))) != null
            }.take(6)
        }
        busy = false
    }

    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding()) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(Ico.Back, { nav.pop() }, tint = cs.onSurface, description = stringResource(R.string.btn_back))
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).focusRequester(fr),
                    placeholder = { Text(stringResource(R.string.search_input_hint)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitted = query.trim(); kb?.hide() }),
                )
                if (query.isNotEmpty()) {
                    IconButton(Ico.Close, { query = ""; submitted = ""; result = null }, description = stringResource(R.string.btn_clear))
                }
            }
        }

        val r = result
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (busy) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pulse(); Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.searching_notes), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (r == null) {
                item {
                    Text(
                        stringResource(R.string.search_intro_msg),
                        color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                r.answer?.let { a ->
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = cs.secondaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Ico.Sparkle, cs.primary, 18.dp)
                                    Spacer(Modifier.width(8.dp))
                                    SectionLabel(stringResource(R.string.section_ai_answer))
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(a, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
                                Spacer(Modifier.height(10.dp))
                                AiHint()
                            }
                        }
                    }
                }
                r.note?.let { item { Text(it, color = cs.outline, style = MaterialTheme.typography.bodySmall) } }
                if (tasks.isNotEmpty()) {
                    item {
                        SectionLabel(stringResource(R.string.section_matching_tasks))
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = LocalTones.current.card,
                            border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(vertical = 6.dp)) {
                                tasks.forEach { task ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { task.cardId?.let { id -> nav.push(Screen.Detail(id)) } }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = task.done,
                                            onCheckedChange = { checked ->
                                                Haptics.tap(ctx)
                                                val updated = task.copy(done = checked, suggested = false)
                                                repo.updateItem(updated)
                                                if (checked) Reminders.cancel(ctx, updated.id) else Reminders.schedule(ctx, updated)
                                            },
                                        )
                                        Column {
                                            Text(task.title, color = cs.onSurface, style = MaterialTheme.typography.bodyLarge)
                                            if (task.start != null) {
                                                Text(whenLabel(ctx, task), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (r.cards.isEmpty() && tasks.isEmpty()) {
                    item {
                        EmptyState(
                            title = stringResource(R.string.empty_search_title),
                            message = stringResource(R.string.empty_search_msg),
                            icon = Ico.Search,
                            modifier = Modifier.padding(top = 32.dp),
                        )
                    }
                }
                if (r.cards.isNotEmpty()) {
                    item {
                        SectionLabel(
                            if (r.answer != null) stringResource(R.string.section_sources)
                            else stringResource(R.string.section_found_notes)
                        )
                    }
                    items(r.cards, key = { it.id }) { c ->
                        Column {
                            CaptureCard(
                                card = c,
                                selected = false,
                                onClick = { nav.push(Screen.Detail(c.id)) },
                                onLongClick = {},
                            )
                            r.hits[c.id]?.let { h ->
                                val s = h.start.coerceIn(0, h.snippet.length)
                                val e = h.end.coerceIn(s, h.snippet.length)
                                Text(
                                    buildAnnotatedString {
                                        withStyle(SpanStyle(color = cs.primary, fontWeight = FontWeight.Medium)) { append(h.field + " · ") }
                                        append(h.snippet.substring(0, s))
                                        withStyle(SpanStyle(color = cs.onSurface, fontWeight = FontWeight.SemiBold)) {
                                            append(h.snippet.substring(s, e))
                                        }
                                        append(h.snippet.substring(e))
                                    },
                                    color = cs.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Single Collection ----------

@Composable
fun CollectionScreen(nav: Nav, id: Long) {
    val cs = MaterialTheme.colorScheme
    val repo = App.instance.repo
    val col by repoState(id) { it.collection(id) }
    val cards by repoState(id) { it.collectionCards(id) }
    var rename by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var removeCard by remember { mutableStateOf<Long?>(null) }
    val c = col

    Column(Modifier.fillMaxSize().background(cs.background)) {
        TopBar(c?.name ?: "", nav) {
            IconButton(Ico.Edit, { rename = true }, description = stringResource(R.string.dialog_rename_collection))
            IconButton(Ico.Trash, { remove = true }, description = stringResource(R.string.dialog_delete_collection_title))
        }
        val list = cards ?: return@Column
        if (list.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.empty_collection_title),
                message = stringResource(R.string.empty_collection_msg),
                icon = Ico.Folder,
                modifier = Modifier.padding(top = 56.dp),
            )
        }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(gridColumns()),
            contentPadding = PaddingValues(16.dp),
            verticalItemSpacing = 12.dp,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(list, key = { it.id }) { card ->
                CaptureCard(
                    card = card,
                    selected = false,
                    onClick = { nav.push(Screen.Detail(card.id)) },
                    onLongClick = { removeCard = card.id },
                )
            }
        }
    }

    if (rename && c != null) {
        var v by remember { mutableStateOf(c.name) }
        var err by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { rename = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.dialog_rename_collection)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = v,
                        onValueChange = { v = it; err = false },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                    )
                    if (err) Text(stringResource(R.string.err_collection_exists), color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { if (repo.renameCollection(id, v)) rename = false else err = true }) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = { TextButton(onClick = { rename = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    if (remove) {
        AlertDialog(
            onDismissRequest = { remove = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.dialog_delete_collection_title)) },
            text = { Text(stringResource(R.string.dialog_delete_collection_msg)) },
            confirmButton = {
                TextButton(onClick = { remove = false; repo.deleteCollection(id); nav.pop() }) {
                    Text(stringResource(R.string.btn_delete), color = cs.error)
                }
            },
            dismissButton = { TextButton(onClick = { remove = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    removeCard?.let { cid ->
        AlertDialog(
            onDismissRequest = { removeCard = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.dialog_remove_from_col_title)) },
            text = { Text(stringResource(R.string.dialog_remove_from_col_msg)) },
            confirmButton = {
                TextButton(onClick = { repo.removeFromCollection(cid, id); removeCard = null }) {
                    Text(stringResource(R.string.btn_remove), color = cs.error)
                }
            },
            dismissButton = { TextButton(onClick = { removeCard = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

// ---------- Trash ----------

@Composable
fun TrashScreen(nav: Nav) {
    val cs = MaterialTheme.colorScheme
    val repo = App.instance.repo
    val cards by repoState { it.trash() }
    var emptyAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(cs.background)) {
        TopBar(stringResource(R.string.trash_title), nav) {
            if (!cards.isNullOrEmpty()) {
                IconButton(Ico.Trash, { emptyAll = true }, tint = cs.error, description = stringResource(R.string.trash_empty_desc))
            }
        }
        Text(
            stringResource(R.string.trash_info_days, TRASH_DAYS),
            color = cs.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        val list = cards ?: return@Column
        if (list.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.empty_trash_title),
                message = stringResource(R.string.empty_trash_msg),
                icon = Ico.Trash,
                modifier = Modifier.padding(top = 56.dp),
            )
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { c ->
                val left = (TRASH_DAYS - ((System.currentTimeMillis() - (c.deletedAt ?: 0)) / 86_400_000L).toInt()).coerceAtLeast(0)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = LocalTones.current.card,
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.displayTitle, color = cs.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.trash_days_left, left), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(Ico.Restore, { repo.restore(c.id) }, tint = cs.primary, description = stringResource(R.string.btn_restore))
                        IconButton(Ico.Trash, { repo.deleteForever(c.id) }, tint = cs.error, description = stringResource(R.string.btn_delete_permanently))
                    }
                }
            }
        }
    }

    if (emptyAll) {
        AlertDialog(
            onDismissRequest = { emptyAll = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.dialog_empty_trash_title)) },
            text = { Text(stringResource(R.string.dialog_empty_trash_msg)) },
            confirmButton = {
                TextButton(onClick = { emptyAll = false; cards?.forEach { repo.deleteForever(it.id) } }) {
                    Text(stringResource(R.string.btn_delete_permanently), color = cs.error)
                }
            },
            dismissButton = { TextButton(onClick = { emptyAll = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

// ---------- Onboarding (Material Design 3) ----------

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Spacer(Modifier.height(28.dp))
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Ico.Mic, cs.onPrimaryContainer, 30.dp)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.onboard_welcome),
            style = MaterialTheme.typography.headlineMedium,
            color = cs.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.onboard_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Tip(
            Ico.Mic,
            stringResource(R.string.onboard_tip1_title),
            stringResource(R.string.onboard_tip1_body),
        )
        Tip(
            Ico.Image,
            stringResource(R.string.onboard_tip2_title),
            stringResource(R.string.onboard_tip2_body),
        )
        Tip(
            Ico.Check,
            stringResource(R.string.onboard_tip3_title),
            stringResource(R.string.onboard_tip3_body),
        )
        Tip(
            Ico.Screen,
            stringResource(R.string.onboard_tip4_title),
            stringResource(R.string.onboard_tip4_body),
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = cs.secondaryContainer.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.onboard_privacy_banner),
                color = cs.onSecondaryContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(14.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Pill(stringResource(R.string.btn_get_started), onDone, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Tip(icon: Ico, title: String, body: String) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = LocalTones.current.card,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(cs.primaryContainer.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, cs.onPrimaryContainer, 18.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(body, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
