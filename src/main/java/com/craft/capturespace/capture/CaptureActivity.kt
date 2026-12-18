package com.craft.capturespace.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.shortcuts.Haptics
import com.craft.capturespace.shortcuts.KeyService
import com.craft.capturespace.shortcuts.KeyTiming
import com.craft.capturespace.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Quick capture bottom sheet (Material Design 3), opened by FAB, Quick Settings tile,
 * Radial Edge Pie menu, button shortcuts or digital assistant.
 * mode = menu | screenshot | voice | meeting | note | photo | gallery.
 */
class CaptureActivity : AppCompatActivity() {
    private var mode by mutableStateOf("menu")
    private var photoFile: File? = null

    private var pendingMeetingMode = false

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) Recording.start(this, meeting = pendingMeetingMode) else { toast(AppLocale.string(this, R.string.err_mic_permission)); mode = "menu" }
    }
    private val micPermission2 = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast(AppLocale.string(this, R.string.err_mic_voice_note))
    }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = photoFile
        if (ok && f != null && f.length() > 0) mode = "photo_note"
        else { f?.delete(); mode = "menu" }
    }
    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) { mode = "menu"; return@registerForActivityResult }
        val ctx = applicationContext
        App.instance.scope.launch { Importer.imageUri(ctx, uri) }
        toast(AppLocale.string(this, R.string.saved_to_app)); finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        if (savedInstanceState == null) intent?.getStringExtra(EXTRA_HAPTIC)?.let { Haptics.shortcut(this, it) }
        val restoredPhoto = savedInstanceState?.getString(KEY_PHOTO)?.let { File(it) }
        if (restoredPhoto != null) {
            photoFile = restoredPhoto
            mode = savedInstanceState.getString(KEY_MODE) ?: "busy"
        } else {
            handle(intent)
        }
        val s = App.instance.settings
        setContent {
            SpaceTheme(mode = s.theme, dynamicColor = s.dynamicColors) { Sheet() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        photoFile?.let { outState.putString(KEY_PHOTO, it.absolutePath); outState.putString(KEY_MODE, mode) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() { super.onResume(); App.visible = true }
    override fun onPause() { super.onPause(); App.visible = false }

    private fun handle(i: Intent?) {
        val m = i?.getStringExtra("mode") ?: if (i?.action == Intent.ACTION_ASSIST) App.instance.settings.assistAction else "menu"
        start(m)
    }

    private fun start(m: String) {
        when (m) {
            "screenshot" -> screenshot()
            "voice" -> { mode = "voice"; if (!Recording.active) askMicAndRecord(meeting = false) }
            "meeting" -> { mode = "voice"; if (!Recording.active) askMicAndRecord(meeting = true) }
            "photo" -> { mode = "busy"; photo() }
            "gallery" -> { mode = "busy"; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            else -> mode = if (Recording.active) "voice" else m
        }
    }

    private fun screenshot() {
        val ks = KeyService.instance
        if (ks == null || Build.VERSION.SDK_INT < 30) {
            mode = "needs_service"
            return
        }
        finish()
        ks.captureScreen(KeyTiming.SCREENSHOT_DELAY_MS)
    }

    private fun askMicAndRecord(meeting: Boolean = false) {
        pendingMeetingMode = meeting
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Recording.start(this, meeting = meeting)
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun photo() {
        val f = App.instance.repo.newFile("jpg")
        photoFile = f
        val uri = FileProvider.getUriForFile(this, "com.filmowca.mindmylo.fileprovider", f)
        try {
            takePhoto.launch(uri)
        } catch (e: Exception) {
            toast(AppLocale.string(this, R.string.err_no_camera))
            mode = "menu"
        }
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()

    @Composable
    private fun Sheet() {
        val cs = MaterialTheme.colorScheme
        Box(
            Modifier
                .fillMaxSize()
                .clickable(enabled = mode == "menu" || mode == "needs_service") { finish() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (mode == "busy") return@Box
            if (mode == "photo_note") { PhotoNotePanel(); return@Box }
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = cs.surfaceContainerLow,
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(12.dp)
                    .clickable(enabled = false) {},
            ) {
                Column(Modifier.padding(22.dp)) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 14.dp)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(cs.outlineVariant)
                    )
                    when (mode) {
                        "voice" -> VoicePanel()
                        "note" -> NotePanel()
                        "needs_service" -> ServicePanel()
                        else -> MenuPanel()
                    }
                }
            }
        }
    }

    @Composable
    private fun MenuPanel() {
        val cs = MaterialTheme.colorScheme
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.capture_sheet_title), style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.btn_open_app),
                color = cs.primary,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        startActivity(Intent(this@CaptureActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big(Ico.Mic, stringResource(R.string.shortcut_voice), primary = true, Modifier.weight(1f)) { start("voice") }
            Big(Ico.Note, stringResource(R.string.card_default_note), primary = false, Modifier.weight(1f)) { start("note") }
            Big(Ico.Screen, stringResource(R.string.shortcut_screen), primary = false, Modifier.weight(1f)) { start("screenshot") }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big(Ico.Camera, stringResource(R.string.shortcut_photo), primary = false, Modifier.weight(1f)) { start("photo") }
            Big(Ico.Image, stringResource(R.string.capture_gallery), primary = false, Modifier.weight(1f)) { start("gallery") }
        }
        Spacer(Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = cs.tertiaryContainer,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .clickable { start("meeting") },
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(cs.tertiary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Ico.Mic, cs.onTertiary, 20.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.shortcut_meeting),
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onTertiaryContainer,
                    )
                    Text(
                        stringResource(R.string.shortcut_meeting_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onTertiaryContainer.copy(alpha = 0.85f),
                    )
                }
            }
        }
    }

    @Composable
    private fun Big(icon: Ico, label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
        val cs = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (primary) cs.primaryContainer else cs.surfaceContainerHigh,
            modifier = modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
        ) {
            Column(
                Modifier.padding(vertical = 18.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, if (primary) cs.onPrimaryContainer else cs.primary, 26.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (primary) cs.onPrimaryContainer else cs.onSurface,
                )
            }
        }
    }

    @Composable
    private fun PhotoNotePanel() {
        val cs = MaterialTheme.colorScheme
        val f = photoFile ?: return
        var text by remember { mutableStateOf("") }
        var voice by remember { mutableStateOf<Pair<File, Long>?>(null) }
        var holding by remember { mutableStateOf(false) }
        var leaving by remember { mutableStateOf(false) }
        var recMs by remember { mutableLongStateOf(0L) }
        LaunchedEffect(holding) { recMs = 0L; while (holding) { recMs = Recording.elapsed(); delay(200) } }
        val scope = rememberCoroutineScope()
        val bmp = remember(f) {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.path, o)
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 1600) s *= 2
            android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })
                ?.asImageBitmap()
        }
        val shown = remember { Animatable(0f) }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
        val savedMsg = stringResource(R.string.saved_to_app)
        val holdMicMsg = stringResource(R.string.hold_mic_toast)
        val save: () -> Unit = save@{
            if (leaving || holding) return@save
            leaving = true
            val v = voice
            Importer.imageFile(this@CaptureActivity, f, text.trim(), audio = v?.first, audioMs = v?.second ?: 0)
            scope.launch {
                shown.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
                toast(savedMsg); finish()
            }
        }
        val micGranted = { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
        BackHandler { save() }
        DisposableEffect(Unit) { onDispose { if (holding) Recording.cancel(applicationContext) } }
        val p = shown.value

        Column(
            Modifier
                .fillMaxSize()
                .background(cs.scrim.copy(alpha = 0.85f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (bmp != null) {
                    Image(
                        bmp,
                        contentDescription = stringResource(R.string.photo_taken_desc),
                        modifier = Modifier
                            .fillMaxWidth(0.84f)
                            .aspectRatio(bmp.width.toFloat() / bmp.height)
                            .graphicsLayer {
                                val s = if (leaving) 0.55f + 0.45f * p else 1.06f - 0.06f * p
                                scaleX = s; scaleY = s; alpha = p
                                translationY = if (leaving) -(1f - p) * size.height * 0.35f else 0f
                            }
                            .border(2.dp, cs.primary, RoundedCornerShape(24.dp))
                            .padding(2.dp)
                            .clip(RoundedCornerShape(22.dp)),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            val barColor by animateColorAsState(if (holding) cs.primary else cs.surfaceContainerHigh, label = "bar")
            val barContentColor = if (holding) cs.onPrimary else cs.onSurface
            Row(
                Modifier
                    .fillMaxWidth(if (leaving) 0.4f + 0.6f * p else 1f)
                    .heightIn(min = 58.dp)
                    .graphicsLayer { alpha = if (leaving) p else 1f }
                    .clip(RoundedCornerShape(28.dp))
                    .background(barColor)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (holding) cs.onPrimary.copy(alpha = 0.2f) else cs.primaryContainer)
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = {
                                if (!micGranted()) { micPermission2.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures }
                                voice?.first?.delete(); voice = null
                                holding = true
                                Recording.start(this@CaptureActivity)
                                tryAwaitRelease()
                                var waited = 0
                                while (!Recording.active && waited < 1500) { delay(50); waited += 50 }
                                voice = if (Recording.active) Recording.stopToFile(this@CaptureActivity) else { Recording.cancel(this@CaptureActivity); null }
                                holding = false
                                if (voice == null) toast(holdMicMsg)
                            })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Ico.Mic, if (holding) cs.onPrimary else cs.onPrimaryContainer, 20.dp)
                }
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    when {
                        holding -> LiveWave(barContentColor, Modifier.fillMaxWidth().height(20.dp))
                        voice != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.voice_note_duration, durationLabel(voice!!.second)),
                                color = cs.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.btn_delete),
                                color = cs.error,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { voice?.first?.delete(); voice = null }
                                    .padding(6.dp),
                            )
                        }
                        else -> TextField(
                            value = text,
                            onValueChange = { text = it },
                            placeholder = { Text(stringResource(R.string.photo_note_hint)) },
                            maxLines = 4,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (holding) {
                    Text(
                        "%02d:%02d".format(recMs / 60000, (recMs / 1000) % 60),
                        color = cs.onPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                } else {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(cs.primary).clickable { save() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Ico.Check, cs.onPrimary, 20.dp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (holding) stringResource(R.string.release_to_keep_voice) else stringResource(R.string.hold_mic_or_discard),
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = !holding && !leaving) {
                        voice?.first?.delete(); f.delete(); finish()
                    }
                    .padding(8.dp),
            )
        }
    }

    @Composable
    private fun LiveWave(ink: Color, modifier: Modifier) {
        val levels = remember { mutableStateListOf<Float>() }
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(Recording.active) {
            while (Recording.active) { levels.add(Recording.level()); if (levels.size > 400) levels.removeAt(0); tick++; delay(120) }
        }
        Canvas(modifier) {
            tick
            val step = 4.dp.toPx()
            val slots = (size.width / step).toInt().coerceAtLeast(1)
            val shown = levels.takeLast(slots)
            val mid = size.height / 2
            for (i in 0 until slots) {
                val x = i * step + step / 2
                if (i < shown.size) {
                    val h = (shown[i] * size.height).coerceAtLeast(2.dp.toPx())
                    drawLine(ink, Offset(x, mid - h / 2), Offset(x, mid + h / 2), 1.8.dp.toPx(), StrokeCap.Round)
                } else {
                    drawCircle(ink.copy(alpha = 0.4f), 0.9.dp.toPx(), Offset(x, mid))
                }
            }
        }
    }

    @Composable
    private fun NotePanel() {
        val cs = MaterialTheme.colorScheme
        var text by remember { mutableStateOf("") }
        val fr = remember { FocusRequester() }
        val savedMsg = stringResource(R.string.saved_to_app)
        LaunchedEffect(Unit) { delay(150); fr.requestFocus() }

        Text(stringResource(R.string.shortcut_note), style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.note_body_hint)) },
            minLines = 3,
            maxLines = 8,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().focusRequester(fr),
        )
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(stringResource(R.string.btn_cancel), { finish() }, filled = false)
            Spacer(Modifier.width(8.dp))
            IconButton(Ico.Mic, { start("voice") }, tint = cs.primary, description = stringResource(R.string.switch_to_voice_desc))
            Spacer(Modifier.weight(1f))
            Pill(
                stringResource(R.string.btn_save),
                {
                    if (Importer.note(this@CaptureActivity, text) != null) toast(savedMsg)
                    finish()
                },
                enabled = text.isNotBlank(),
            )
        }
    }

    @Composable
    private fun VoicePanel() {
        val cs = MaterialTheme.colorScheme
        var elapsed by remember { mutableLongStateOf(0L) }
        val levels = remember { mutableStateListOf<Float>() }
        val savedMsg = stringResource(R.string.saved_to_app)
        val noAudioMsg = stringResource(R.string.no_audio_detected)
        LaunchedEffect(Recording.active, Recording.paused) {
            while (Recording.active) {
                elapsed = Recording.elapsed()
                if (!Recording.paused) {
                    levels.add(Recording.level())
                    if (levels.size > 400) levels.removeAt(0)
                }
                delay(180)
            }
        }

        val voiceTitle = when {
            Recording.isMeeting && Recording.paused -> stringResource(R.string.meeting_paused_title)
            Recording.isMeeting -> stringResource(R.string.meeting_recording_title)
            Recording.paused -> stringResource(R.string.recording_paused_title)
            else -> stringResource(R.string.recording_title)
        }
        val elapsedSec = elapsed / 1000L
        val elapsedFmt = if (elapsedSec >= 3600L) {
            "%d:%02d:%02d".format(elapsedSec / 3600L, (elapsedSec / 60L) % 60L, elapsedSec % 60L)
        } else {
            "%02d:%02d".format(elapsedSec / 60L, elapsedSec % 60L)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (Recording.paused) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(cs.outline))
            } else {
                Pulse(color = cs.error, size = 10.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(voiceTitle, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Spacer(Modifier.weight(1f))
            Text(
                elapsedFmt,
                style = MaterialTheme.typography.titleLarge,
                color = cs.primary,
            )
        }
        Spacer(Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = cs.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth().height(60.dp),
        ) {
            Box(Modifier.fillMaxSize().padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                val waveColor = cs.primary
                if (Recording.active) {
                    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                        val step = 4.5.dp.toPx()
                        val slots = (size.width / step).toInt().coerceAtLeast(1)
                        val shown = levels.takeLast(slots)
                        val mid = size.height / 2
                        val bw = 2.dp.toPx()
                        for (i in 0 until slots) {
                            val x = i * step + step / 2
                            if (i < shown.size) {
                                val h = (shown[i] * size.height).coerceAtLeast(3.dp.toPx())
                                drawLine(waveColor, Offset(x, mid - h / 2), Offset(x, mid + h / 2), bw, StrokeCap.Round)
                            } else {
                                drawCircle(waveColor.copy(alpha = 0.35f), 1.dp.toPx(), Offset(x, mid))
                            }
                        }
                    }
                } else {
                    Text(stringResource(R.string.starting_mic), color = cs.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.mark_moment_hint),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = Recording.note,
            onValueChange = { Recording.note = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
            placeholder = { Text(stringResource(R.string.optional_rec_note_hint)) },
            shape = RoundedCornerShape(16.dp),
        )
        if (Recording.marks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.marked_moments_prefix) + Recording.marks.joinToString("  ") { "⚑ " + durationLabel(it) },
                style = MaterialTheme.typography.bodySmall,
                color = cs.primary,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(stringResource(R.string.btn_discard), { Recording.cancel(this@CaptureActivity); finish() }, filled = false)
            Spacer(Modifier.weight(1f))
            FilledTonalIconButton(
                onClick = {
                    Haptics.tap(this@CaptureActivity)
                    if (Recording.paused) Recording.resume(this@CaptureActivity) else Recording.pause(this@CaptureActivity)
                },
                enabled = Recording.active,
                modifier = Modifier.size(52.dp),
            ) {
                Icon(
                    if (Recording.paused) Ico.Play else Ico.Pause,
                    cs.onSecondaryContainer,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(
                onClick = { Haptics.tap(this@CaptureActivity); Recording.mark() },
                enabled = Recording.active,
                modifier = Modifier.size(52.dp),
            ) {
                Icon(Ico.Flag, cs.onSecondaryContainer)
            }
            Spacer(Modifier.width(10.dp))
            FloatingActionButton(
                onClick = {
                    if (!Recording.active) return@FloatingActionButton
                    val id = Recording.stopAndSave(this@CaptureActivity)
                    toast(if (id != null) savedMsg else noAudioMsg)
                    finish()
                },
                shape = RoundedCornerShape(20.dp),
                containerColor = cs.primary,
                contentColor = cs.onPrimary,
                modifier = Modifier.height(56.dp).padding(horizontal = 2.dp),
            ) {
                Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.Stop, cs.onPrimary, 20.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.btn_save), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }

    @Composable
    private fun ServicePanel() {
        val cs = MaterialTheme.colorScheme
        Text(stringResource(R.string.enable_screen_service_title), style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            if (Build.VERSION.SDK_INT < 30) stringResource(R.string.screen_capture_android11)
            else stringResource(R.string.a11y_dialog_body),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Row {
            Pill(stringResource(R.string.btn_not_now), { finish() }, filled = false)
            Spacer(Modifier.weight(1f))
            if (Build.VERSION.SDK_INT >= 30) {
                Pill(stringResource(R.string.btn_open_settings), {
                    startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    finish()
                })
            }
        }
    }

    companion object {
        const val ACTION = "com.filmowca.mindmylo.action.CAPTURE"
        const val EXTRA_HAPTIC = "haptic"
        private const val KEY_PHOTO = "photo_file"
        private const val KEY_MODE = "mode"
    }
}
