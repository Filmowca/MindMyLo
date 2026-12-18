@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.craft.capturespace.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.LruCache
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.Pipeline
import com.craft.capturespace.data.Card
import com.craft.capturespace.data.Meta
import com.craft.capturespace.data.PlanItem
import com.craft.capturespace.data.Repo
import com.craft.capturespace.data.Status
import com.craft.capturespace.data.TYPE_IMAGE
import com.craft.capturespace.data.TYPE_VOICE
import com.craft.capturespace.shortcuts.Haptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Odświeża dane po każdej zmianie w lokalnej bazie SQLite. */
@Composable
fun <T> repoState(vararg keys: Any?, load: (Repo) -> T): State<T?> {
    val repo = App.instance.repo
    val ver by repo.changes.collectAsState()
    return produceState<T?>(initialValue = null, ver, *keys) {
        value = withContext(Dispatchers.IO) { load(repo) }
    }
}

// ---------- ikony wektorowe ----------

enum class Ico { Mic, Camera, Image, Note, Screen, Stop, Pause, Play, Flag, Back, Search, Gear, More, Plus, Check, Trash, Share, Close, Calendar, Folder, Sparkle, Restore, Edit, Coffee, Warning, Copy, ArrowUp, ArrowDown }

@Composable
fun Icon(kind: Ico, tint: Color = MaterialTheme.colorScheme.onSurface, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawIco(kind, tint) }
}

private fun DrawScope.drawIco(k: Ico, c: Color) {
    val w = size.width
    val sw = w * 0.088f
    val st = Stroke(width = sw, cap = StrokeCap.Round)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(c, Offset(x1 * w, y1 * w), Offset(x2 * w, y2 * w), sw, StrokeCap.Round)
    when (k) {
        Ico.Mic -> {
            drawRoundRect(c, Offset(0.36f * w, 0.12f * w), Size(0.28f * w, 0.46f * w), CornerRadius(0.14f * w), style = st)
            drawArc(c, 0f, 180f, false, Offset(0.24f * w, 0.30f * w), Size(0.52f * w, 0.42f * w), style = st)
            line(0.5f, 0.72f, 0.5f, 0.88f)
        }
        Ico.Camera -> {
            drawRoundRect(c, Offset(0.12f * w, 0.28f * w), Size(0.76f * w, 0.54f * w), CornerRadius(0.10f * w), style = st)
            drawCircle(c, 0.14f * w, Offset(0.5f * w, 0.55f * w), style = st)
            line(0.36f, 0.28f, 0.42f, 0.18f); line(0.42f, 0.18f, 0.58f, 0.18f); line(0.58f, 0.18f, 0.64f, 0.28f)
        }
        Ico.Image -> {
            drawRoundRect(c, Offset(0.14f * w, 0.18f * w), Size(0.72f * w, 0.64f * w), CornerRadius(0.10f * w), style = st)
            drawCircle(c, 0.06f * w, Offset(0.36f * w, 0.38f * w))
            line(0.2f, 0.74f, 0.42f, 0.52f); line(0.42f, 0.52f, 0.56f, 0.64f); line(0.56f, 0.64f, 0.66f, 0.54f); line(0.66f, 0.54f, 0.8f, 0.68f)
        }
        Ico.Note -> {
            drawRoundRect(c, Offset(0.2f * w, 0.12f * w), Size(0.6f * w, 0.76f * w), CornerRadius(0.10f * w), style = st)
            line(0.33f, 0.36f, 0.67f, 0.36f); line(0.33f, 0.5f, 0.67f, 0.5f); line(0.33f, 0.64f, 0.55f, 0.64f)
        }
        Ico.Screen -> {
            line(0.15f, 0.32f, 0.15f, 0.15f); line(0.15f, 0.15f, 0.32f, 0.15f)
            line(0.68f, 0.15f, 0.85f, 0.15f); line(0.85f, 0.15f, 0.85f, 0.32f)
            line(0.85f, 0.68f, 0.85f, 0.85f); line(0.85f, 0.85f, 0.68f, 0.85f)
            line(0.32f, 0.85f, 0.15f, 0.85f); line(0.15f, 0.85f, 0.15f, 0.68f)
            drawCircle(c, 0.08f * w, Offset(0.5f * w, 0.5f * w))
        }
        Ico.Stop -> drawRoundRect(c, Offset(0.28f * w, 0.28f * w), Size(0.44f * w, 0.44f * w), CornerRadius(0.08f * w))
        Ico.Pause -> {
            drawRoundRect(c, Offset(0.28f * w, 0.22f * w), Size(0.14f * w, 0.56f * w), CornerRadius(0.05f * w))
            drawRoundRect(c, Offset(0.58f * w, 0.22f * w), Size(0.14f * w, 0.56f * w), CornerRadius(0.05f * w))
        }
        Ico.Play -> {
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(0.32f * w, 0.2f * w); lineTo(0.8f * w, 0.5f * w); lineTo(0.32f * w, 0.8f * w); close()
            }
            drawPath(p, c)
        }
        Ico.Flag -> {
            line(0.28f, 0.12f, 0.28f, 0.9f)
            line(0.28f, 0.16f, 0.76f, 0.16f); line(0.76f, 0.16f, 0.64f, 0.33f); line(0.64f, 0.33f, 0.76f, 0.5f); line(0.76f, 0.5f, 0.28f, 0.5f)
        }
        Ico.Back -> { line(0.62f, 0.2f, 0.32f, 0.5f); line(0.32f, 0.5f, 0.62f, 0.8f) }
        Ico.Search -> { drawCircle(c, 0.24f * w, Offset(0.44f * w, 0.44f * w), style = st); line(0.62f, 0.62f, 0.84f, 0.84f) }
        Ico.Gear -> {
            drawCircle(c, 0.26f * w, Offset(0.5f * w, 0.5f * w), style = st)
            drawCircle(c, 0.08f * w, Offset(0.5f * w, 0.5f * w), style = st)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val x1 = 0.5f + 0.3f * Math.cos(a).toFloat(); val y1 = 0.5f + 0.3f * Math.sin(a).toFloat()
                val x2 = 0.5f + 0.4f * Math.cos(a).toFloat(); val y2 = 0.5f + 0.4f * Math.sin(a).toFloat()
                line(x1, y1, x2, y2)
            }
        }
        Ico.More -> for (i in 0..2) drawCircle(c, 0.065f * w, Offset(0.5f * w, (0.25f + i * 0.25f) * w))
        Ico.Plus -> { line(0.5f, 0.2f, 0.5f, 0.8f); line(0.2f, 0.5f, 0.8f, 0.5f) }
        Ico.Check -> { line(0.2f, 0.52f, 0.42f, 0.72f); line(0.42f, 0.72f, 0.8f, 0.3f) }
        Ico.Trash -> {
            line(0.18f, 0.26f, 0.82f, 0.26f); line(0.4f, 0.14f, 0.6f, 0.14f)
            drawRoundRect(c, Offset(0.26f * w, 0.26f * w), Size(0.48f * w, 0.6f * w), CornerRadius(0.08f * w), style = st)
            line(0.43f, 0.4f, 0.43f, 0.72f); line(0.57f, 0.4f, 0.57f, 0.72f)
        }
        Ico.Share -> {
            drawCircle(c, 0.09f * w, Offset(0.72f * w, 0.24f * w), style = st)
            drawCircle(c, 0.09f * w, Offset(0.28f * w, 0.5f * w), style = st)
            drawCircle(c, 0.09f * w, Offset(0.72f * w, 0.76f * w), style = st)
            line(0.36f, 0.45f, 0.64f, 0.29f); line(0.36f, 0.55f, 0.64f, 0.71f)
        }
        Ico.Close -> { line(0.25f, 0.25f, 0.75f, 0.75f); line(0.75f, 0.25f, 0.25f, 0.75f) }
        Ico.Calendar -> {
            drawRoundRect(c, Offset(0.14f * w, 0.2f * w), Size(0.72f * w, 0.66f * w), CornerRadius(0.10f * w), style = st)
            line(0.14f, 0.38f, 0.86f, 0.38f); line(0.34f, 0.12f, 0.34f, 0.26f); line(0.66f, 0.12f, 0.66f, 0.26f)
        }
        Ico.Folder -> {
            line(0.12f, 0.24f, 0.4f, 0.24f); line(0.4f, 0.24f, 0.48f, 0.34f)
            drawRoundRect(c, Offset(0.12f * w, 0.34f * w), Size(0.76f * w, 0.5f * w), CornerRadius(0.08f * w), style = st)
            line(0.12f, 0.24f, 0.12f, 0.4f)
        }
        Ico.Sparkle -> {
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(0.5f * w, 0.1f * w); quadraticTo(0.55f * w, 0.45f * w, 0.9f * w, 0.5f * w)
                quadraticTo(0.55f * w, 0.55f * w, 0.5f * w, 0.9f * w); quadraticTo(0.45f * w, 0.55f * w, 0.1f * w, 0.5f * w)
                quadraticTo(0.45f * w, 0.45f * w, 0.5f * w, 0.1f * w); close()
            }
            drawPath(p, c)
        }
        Ico.Restore -> {
            drawArc(c, 200f, 290f, false, Offset(0.18f * w, 0.18f * w), Size(0.64f * w, 0.64f * w), style = st)
            line(0.2f, 0.28f, 0.2f, 0.46f); line(0.2f, 0.46f, 0.37f, 0.42f)
        }
        Ico.Edit -> { line(0.22f, 0.78f, 0.7f, 0.3f); line(0.62f, 0.22f, 0.78f, 0.38f); line(0.22f, 0.78f, 0.2f, 0.82f) }
        Ico.Coffee -> {
            drawRoundRect(c, Offset(0.15f * w, 0.36f * w), Size(0.52f * w, 0.40f * w), CornerRadius(0.12f * w), style = st)
            drawArc(c, -90f, 180f, false, Offset(0.57f * w, 0.42f * w), Size(0.25f * w, 0.24f * w), style = st)
            line(0.12f, 0.86f, 0.74f, 0.86f)
            line(0.32f, 0.14f, 0.32f, 0.25f)
            line(0.50f, 0.14f, 0.50f, 0.25f)
        }
        Ico.Warning -> {
            val tri = androidx.compose.ui.graphics.Path().apply {
                moveTo(0.50f * w, 0.14f * w)
                lineTo(0.88f * w, 0.83f * w)
                lineTo(0.12f * w, 0.83f * w)
                close()
            }
            drawPath(tri, c, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            line(0.50f, 0.39f, 0.50f, 0.59f)
            drawCircle(c, 0.055f * w, Offset(0.50f * w, 0.71f * w))
        }
        Ico.Copy -> {
            drawRoundRect(c, Offset(0.32f * w, 0.28f * w), Size(0.50f * w, 0.56f * w), CornerRadius(0.09f * w), style = st)
            line(0.20f, 0.66f, 0.20f, 0.22f)
            line(0.20f, 0.22f, 0.62f, 0.22f)
        }
        Ico.ArrowUp -> {
            line(0.50f, 0.80f, 0.50f, 0.22f)
            line(0.26f, 0.44f, 0.50f, 0.20f)
            line(0.74f, 0.44f, 0.50f, 0.20f)
        }
        Ico.ArrowDown -> {
            line(0.50f, 0.20f, 0.50f, 0.78f)
            line(0.26f, 0.56f, 0.50f, 0.80f)
            line(0.74f, 0.56f, 0.50f, 0.80f)
        }
    }
}

@Composable
fun IconButton(
    kind: Ico,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    description: String? = null,
) {
    val ctx = LocalContext.current
    Box(
        modifier.size(42.dp).clip(CircleShape).clickable(onClickLabel = description) { Haptics.tap(ctx); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(kind, tint) }
}

// ---------- obrazy ----------

object Thumbs {
    private val cache = LruCache<String, Bitmap>(40)
    fun cached(path: String, max: Int): Bitmap? = cache.get("$path#$max")

    /** Drops every cached thumbnail (after a backup restore replaced the files). */
    fun clear() = cache.evictAll()

    fun load(path: String, max: Int): Bitmap? {
        cached(path, max)?.let { return it }
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
            var b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
            val rot = try {
                when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Exception) { 0f }
            if (rot != 0f) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
            cache.put("$path#$max", b)
            b
        } catch (e: Exception) {
            null
        }
    }
}

@Composable
fun CaptureImage(path: String, max: Int, modifier: Modifier = Modifier, crop: Boolean = true, keepRatio: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val bmp by produceState(Thumbs.cached(path, max), path, max) {
        value = withContext(Dispatchers.IO) { Thumbs.load(path, max) }
    }
    val b = bmp
    if (b == null) {
        Box(modifier.background(cs.surfaceContainerHigh).then(if (keepRatio) Modifier.aspectRatio(0.75f) else Modifier))
    } else {
        Image(
            bitmap = b.asImageBitmap(), contentDescription = null,
            contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            modifier = modifier.then(if (keepRatio) Modifier.aspectRatio((b.width.toFloat() / b.height).coerceIn(0.45f, 1.8f)) else Modifier)
        )
    }
}

// ---------- układ adaptacyjny ----------

val CARD_MIN_WIDTH = 160.dp

@Composable
fun gridColumns(): Int {
    val w = LocalConfiguration.current.screenWidthDp
    return ((w - 24) / CARD_MIN_WIDTH.value.toInt()).coerceIn(2, 6)
}

const val READABLE_MAX_DP = 720

@Composable
fun Centered(maxDp: Int = READABLE_MAX_DP, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxDp.dp).fillMaxSize()) { content() }
    }
}

// ---------- komponenty Material Design 3 ----------

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

@Composable
fun Chip(text: String, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val bg = if (selected) cs.secondaryContainer else cs.surfaceContainerHigh
    val fg = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = if (selected) BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f)) else null,
        modifier = if (onClick != null) Modifier.clip(RoundedCornerShape(12.dp)).clickable { Haptics.tap(ctx); onClick() } else Modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected && onClick != null) {
                Icon(Ico.Check, fg, 15.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
        }
    }
}

/** Przycisk akcji w stylu Material Design 3 (wypełniony, obrysowany lub ostrzegawczy). */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(50)
    when {
        danger && filled -> Button(
            onClick = { Haptics.tap(ctx); onClick() },
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            modifier = modifier,
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }

        danger -> OutlinedButton(
            onClick = { Haptics.tap(ctx); onClick() },
            enabled = enabled,
            shape = shape,
            border = BorderStroke(1.dp, cs.error.copy(alpha = 0.6f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            modifier = modifier,
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }

        filled -> Button(
            onClick = { Haptics.tap(ctx); onClick() },
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            modifier = modifier,
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }

        else -> FilledTonalButton(
            onClick = { Haptics.tap(ctx); onClick() },
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = cs.secondaryContainer.copy(alpha = 0.65f),
                contentColor = cs.onSecondaryContainer,
            ),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            modifier = modifier,
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
}

@Composable
fun Pulse(color: Color = MaterialTheme.colorScheme.primary, size: Dp = 8.dp) {
    val tr = rememberInfiniteTransition(label = "pulse")
    val a by tr.animateFloat(0.25f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(size).alpha(a).clip(CircleShape).background(color))
}

fun timeLabel(ms: Long): String =
    DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

/** Localized date and time for the chronological notes feed (e.g. "Today, 14:35", "7 Dec 2026, 18:20"). */
fun fullDateTimeLabel(ctx: Context, ms: Long): String {
    val todayStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val time = DateFormat.getTimeFormat(ctx).format(Date(ms))
    return when {
        ms >= todayStart -> AppLocale.string(ctx, R.string.when_today_time, time)
        ms >= todayStart - 86_400_000L -> AppLocale.string(ctx, R.string.when_yesterday_time, time)
        else -> Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", AppLocale.activeLocale()))
    }
}

fun durationLabel(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun StatusLine(card: Card) {
    val cs = MaterialTheme.colorScheme
    val progressMap by Pipeline.progress.collectAsState()
    val prog = progressMap[card.id]
    when (card.status) {
        Status.PENDING, Status.PROCESSING -> Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pulse(); Spacer(Modifier.width(6.dp))
                val label = when {
                    prog != null && prog.stage == "transcribing" && prog.total > 1 ->
                        stringResource(R.string.meeting_progress_transcribing, prog.done, prog.total)
                    prog != null && prog.stage == "summarising" && prog.total > 1 ->
                        stringResource(R.string.meeting_progress_summarising, prog.done, prog.total)
                    card.type == TYPE_VOICE -> stringResource(R.string.status_summarising)
                    else -> stringResource(R.string.status_analysing)
                }
                Text(label, style = MaterialTheme.typography.bodySmall, color = cs.primary)
            }
            if (prog != null && prog.total > 1) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (prog.done.toFloat() / prog.total.toFloat()).coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                )
            }
        }
        Status.UPDATING -> Row(verticalAlignment = Alignment.CenterVertically) {
            Pulse(); Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.status_updating), style = MaterialTheme.typography.bodySmall, color = cs.primary)
        }
        Status.FAILED -> Text(stringResource(R.string.status_failed_tap), style = MaterialTheme.typography.bodySmall, color = cs.error)
        Status.OFFLINE -> Text(stringResource(R.string.status_waiting_conn), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        Status.NO_KEY, Status.OFF -> Text(stringResource(R.string.status_not_analysed), style = MaterialTheme.typography.bodySmall, color = cs.outline)
        else -> {}
    }
}

/** Karta notatki / nagrania w stylu Google Keep i Dyktafonu Google (Material Design 3, zaokrąglone rogi 20 dp). */
@Composable
fun CaptureCard(
    card: Card,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    tasks: List<PlanItem> = emptyList(),
    onToggleTask: ((PlanItem) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onTagClick: ((String) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val ctxH = LocalContext.current
    val shape = RoundedCornerShape(Dimens.RadiusM)
    val containerColor = if (selected) cs.secondaryContainer.copy(alpha = 0.55f) else LocalTones.current.card
    val borderStroke = if (selected) BorderStroke(2.dp, cs.primary) else BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.45f))
    val deleteLabel = stringResource(R.string.menu_delete_note)
    val copySummaryLabel = stringResource(R.string.btn_copy_summary)
    val shareSummaryLabel = stringResource(R.string.btn_share_summary)
    val previewUnavailable = stringResource(R.string.preview_unavailable_short)
    val isMeeting = Meta.isMeeting(card.meta)
    val canShareSummary = card.summary.isNotBlank() || card.note.isNotBlank() || tasks.isNotEmpty() || card.actions.isNotEmpty()

    Surface(
        shape = shape,
        color = containerColor,
        border = borderStroke,
        tonalElevation = if (selected) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { Haptics.shortcut(ctxH, "long-press"); onLongClick() },
            ),
    ) {
        Column {
            when (card.type) {
                TYPE_IMAGE -> card.file?.let {
                    CaptureImage(it, 520, Modifier.fillMaxWidth().heightIn(max = 220.dp), crop = true)
                }
                else -> {
                    Meta.link(card.meta)?.takeIf { it.ok }?.image?.takeIf { File(it).exists() }?.let {
                        CaptureImage(it, 520, Modifier.fillMaxWidth().height(150.dp), crop = true)
                    }
                    Meta.doc(card.meta)?.cover?.takeIf { File(it).exists() }?.let {
                        Box(
                            Modifier.fillMaxWidth().height(160.dp).background(cs.surfaceContainer).padding(top = 12.dp, start = 14.dp, end = 14.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            CaptureImage(it, 480, Modifier.fillMaxHeight().clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)), crop = false)
                        }
                    }
                }
            }

            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                // Wiersz nagłówkowy z ikoną typu, wyraźną datą/godziną oraz szybkim usuwaniem
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    val typeIcon = when (card.type) {
                        TYPE_VOICE -> Ico.Mic
                        TYPE_IMAGE -> Ico.Image
                        else -> Ico.Note
                    }
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(cs.primaryContainer.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(typeIcon, cs.onPrimaryContainer, 14.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = fullDateTimeLabel(ctxH, card.created) +
                            if (isMeeting) " · " + stringResource(R.string.badge_meeting) else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMeeting) cs.primary else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (canShareSummary && !selected) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = copySummaryLabel) {
                                Haptics.tap(ctxH)
                                Export.copySummary(ctxH, card, tasks)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Ico.Copy, cs.onSurfaceVariant, 16.dp)
                        }
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = shareSummaryLabel) {
                                Haptics.tap(ctxH)
                                Export.shareSummary(ctxH, card, tasks)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Ico.Share, cs.primary, 16.dp)
                        }
                    }
                    if (onDelete != null && !selected) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = deleteLabel) {
                                Haptics.tap(ctxH)
                                onDelete()
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Ico.Trash, cs.outline, 17.dp)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                val body = when {
                    card.meta != null && (Meta.doc(card.meta) != null || Meta.link(card.meta) != null) ->
                        card.summary.ifBlank {
                            Meta.link(card.meta)?.let { l -> card.note.trim().takeIf { it != l.url && it != l.finalUrl }?.take(300) } ?: ""
                        }
                    card.summary.isNotBlank() -> card.summary
                    else -> card.note
                }

                Text(
                    text = card.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (body.isNotBlank() && body.trim() != card.displayTitle.trim()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val link = Meta.link(card.meta)
                val doc = Meta.doc(card.meta)
                val source = doc?.let { d -> listOfNotNull(d.label, d.pages?.let { Meta.count(it, d.unit) }).joinToString(" · ") }
                    ?: link?.let { l -> if (l.failed) "${l.site ?: l.host} · $previewUnavailable" else l.site ?: l.host }
                if (source != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(source, style = MaterialTheme.typography.bodySmall, color = cs.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                // Pigułka nagrania w stylu Dyktafonu Google
                if (card.type == TYPE_VOICE) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = cs.secondaryContainer.copy(alpha = 0.6f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Ico.Play, cs.primary, 14.dp)
                            Spacer(Modifier.width(6.dp))
                            Waveform(seed = card.id, modifier = Modifier.width(36.dp).height(14.dp), color = cs.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                durationLabel(card.durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSecondaryContainer,
                            )
                        }
                    }
                }

                // Lista przypomnień / zadań do odhaczenia bezpośrednio na karcie notatki
                if (tasks.isNotEmpty() && onToggleTask != null) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.35f))
                    Spacer(Modifier.height(6.dp))
                    tasks.take(4).forEach { task ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { Haptics.tap(ctxH); onToggleTask(task) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = task.done,
                                onCheckedChange = { Haptics.tap(ctxH); onToggleTask(task) },
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (task.done) cs.outline else cs.onSurface,
                                textDecoration = if (task.done) TextDecoration.LineThrough else null,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (card.tags.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        card.tags.take(4).forEach { tag ->
                            AssistChip(
                                onClick = {
                                    Haptics.tap(ctxH)
                                    if (onTagClick != null) onTagClick(tag) else onClick()
                                },
                                label = {
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(28.dp),
                            )
                        }
                    }
                }

                val showStatus = card.status in setOf(Status.PENDING, Status.PROCESSING, Status.UPDATING, Status.FAILED, Status.OFFLINE)
                if (showStatus) {
                    Spacer(Modifier.height(8.dp))
                    StatusLine(card)
                }
            }
        }
    }
}

@Composable
fun Waveform(seed: Long, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier) {
        val bar = Dimens.SpectrumBar.toPx()
        val maxHalf = minOf(Dimens.SpectrumMaxHalf.toPx(), size.height / 2)
        val minHalf = 1.5.dp.toPx()
        val n = maxOf(1, (size.width / (bar * 2)).toInt())
        val gap = size.width / n
        var x = seed * 2654435761L
        for (i in 0 until n) {
            x = x xor (x shl 13); x = x xor (x ushr 7); x = x xor (x shl 17)
            val half = minHalf + (((x ushr 33) and 0xFF) / 255f) * (maxHalf - minHalf)
            val cx = i * gap + gap / 2
            drawLine(color, Offset(cx, size.height / 2 - half), Offset(cx, size.height / 2 + half), bar, StrokeCap.Round)
        }
    }
}

@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier, icon: Ico = Ico.Note) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, cs.onPrimaryContainer, 30.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun A11yDisclosureDialog(onAccept: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.a11y_dialog_title)) },
        text = { Text(stringResource(R.string.a11y_dialog_body), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onAccept) { Text(stringResource(R.string.a11y_accept_btn)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_not_now)) }
        },
    )
}

@Composable
fun AiHint(text: String = stringResource(R.string.ai_hint_default)) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.secondaryContainer.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ico.Sparkle, cs.primary, 18.dp)
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = cs.onSecondaryContainer)
        }
    }
}
