package com.craft.capturespace.capture

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.ai.Pipeline
import com.craft.capturespace.data.Meta
import com.craft.capturespace.data.Notifications
import com.craft.capturespace.data.TYPE_VOICE
import com.craft.capturespace.widget.MindMyloWidgetProvider
import java.io.File

/** Live state of the one recording (voice note or long background meeting) that can run at a time. */
object Recording {
    var active by mutableStateOf(false)
    var paused by mutableStateOf(false)
    var isMeeting by mutableStateOf(false)
    var startedAt by mutableLongStateOf(0L)
    internal var accumulatedMs by mutableLongStateOf(0L)
    var level by mutableStateOf(0f)
    val marks = mutableStateListOf<Long>()
    var note by mutableStateOf("")
    internal var recorder: MediaRecorder? = null
    internal var file: File? = null

    fun elapsed(): Long = when {
        !active -> 0L
        paused -> accumulatedMs
        else -> accumulatedMs + (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
    }

    fun level(): Float = try {
        if (paused) 0f else {
            val a = recorder?.maxAmplitude ?: 0
            (Math.sqrt(a / 32767.0)).toFloat().coerceIn(0f, 1f)
        }
    } catch (_: Exception) { 0f }

    fun mark() {
        if (active) marks.add(elapsed())
    }

    fun start(ctx: Context, meeting: Boolean = false): Boolean {
        if (active) return true
        val action = if (meeting) RecordService.START_MEETING else RecordService.START
        val i = Intent(ctx, RecordService::class.java).setAction(action)
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        return true
    }

    fun pause(ctx: Context) {
        if (!active || paused) return
        ctx.startService(Intent(ctx, RecordService::class.java).setAction(RecordService.PAUSE))
    }

    fun resume(ctx: Context) {
        if (!active || !paused) return
        ctx.startService(Intent(ctx, RecordService::class.java).setAction(RecordService.RESUME))
    }

    internal fun pauseInternal(): Boolean {
        val rec = recorder ?: return false
        if (!active || paused) return false
        return try {
            rec.pause()
            accumulatedMs += (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
            paused = true
            true
        } catch (_: Exception) {
            false
        }
    }

    internal fun resumeInternal(): Boolean {
        val rec = recorder ?: return false
        if (!active || !paused) return false
        return try {
            rec.resume()
            startedAt = SystemClock.elapsedRealtime()
            paused = false
            true
        } catch (_: Exception) {
            false
        }
    }

    fun stopAndSave(ctx: Context): Long? {
        val rec = recorder ?: return null
        val f = file
        val duration = elapsed()
        val m = marks.toList()
        val n = note
        val wasMeeting = isMeeting
        try { rec.stop() } catch (_: Exception) { f?.delete() }
        rec.release()
        recorder = null
        file = null
        active = false
        paused = false
        isMeeting = false
        accumulatedMs = 0L
        marks.clear()
        note = ""
        ctx.stopService(Intent(ctx, RecordService::class.java))
        if (f == null || !f.exists() || f.length() == 0L) return null
        val repo = App.instance.repo
        val id = repo.insertCard(
            TYPE_VOICE,
            note = n,
            file = f.absolutePath,
            mime = "audio/aac",
            durationMs = duration,
            marks = m,
            meta = if (wasMeeting) Meta.meetingJson() else null,
        )
        MindMyloWidgetProvider.refreshAll(ctx)
        if (App.instance.settings.autoAnalyze) Pipeline.enqueue(ctx, id) else repo.setStatus(id, com.craft.capturespace.data.Status.OFF)
        return id
    }

    fun stopToFile(ctx: Context): Pair<File, Long>? {
        val rec = recorder ?: run { cancel(ctx); return null }
        val f = file
        val duration = elapsed()
        var ok = true
        try { rec.stop() } catch (_: Exception) { ok = false }
        rec.release()
        recorder = null
        file = null
        active = false
        paused = false
        isMeeting = false
        accumulatedMs = 0L
        marks.clear()
        note = ""
        ctx.stopService(Intent(ctx, RecordService::class.java))
        if (!ok || f == null || !f.exists() || f.length() == 0L) { f?.delete(); return null }
        return f to duration
    }

    fun cancel(ctx: Context) {
        try { recorder?.stop() } catch (_: Exception) {}
        recorder?.release()
        file?.delete()
        recorder = null
        file = null
        active = false
        paused = false
        isMeeting = false
        accumulatedMs = 0L
        marks.clear()
        note = ""
        ctx.stopService(Intent(ctx, RecordService::class.java))
    }
}

/** Keeps the microphone running in the background or with the screen locked (FOREGROUND_SERVICE_MICROPHONE). */
class RecordService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> begin(meeting = false)
            START_MEETING -> begin(meeting = true)
            PAUSE -> if (Recording.pauseInternal()) refreshNotification()
            RESUME -> if (Recording.resumeInternal()) refreshNotification()
            MARK -> Recording.mark()
            STOP -> Recording.stopAndSave(this)
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, RecordService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseResumeAction = if (Recording.paused) RESUME else PAUSE
        val pauseResumeLabel = AppLocale.string(
            this,
            if (Recording.paused) R.string.btn_resume else R.string.btn_pause,
        )
        val pauseResumePi = PendingIntent.getService(
            this, 4,
            Intent(this, RecordService::class.java).setAction(pauseResumeAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val markPi = PendingIntent.getService(
            this, 2,
            Intent(this, RecordService::class.java).setAction(MARK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openMode = if (Recording.isMeeting) "meeting" else "voice"
        val openPi = PendingIntent.getActivity(
            this, 3,
            Intent(this, CaptureActivity::class.java)
                .setAction(CaptureActivity.ACTION)
                .putExtra("mode", openMode),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val titleRes = when {
            Recording.isMeeting && Recording.paused -> R.string.meeting_paused_title
            Recording.isMeeting -> R.string.meeting_recording_title
            Recording.paused -> R.string.recording_paused_title
            else -> R.string.recording_title
        }
        val elapsedMs = Recording.elapsed()
        val elapsedSec = elapsedMs / 1000L
        val fmtElapsed = if (elapsedSec >= 3600L) {
            "%d:%02d:%02d".format(elapsedSec / 3600L, (elapsedSec / 60L) % 60L, elapsedSec % 60L)
        } else {
            "%02d:%02d".format(elapsedSec / 60L, elapsedSec % 60L)
        }

        val builder = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, Notifications.CH_RECORD) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(AppLocale.string(this, titleRes))
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, pauseResumeLabel, pauseResumePi).build())
            .addAction(Notification.Action.Builder(null, AppLocale.string(this, R.string.notif_mark_moment), markPi).build())
            .addAction(Notification.Action.Builder(null, AppLocale.string(this, R.string.btn_stop), stopPi).build())

        if (Recording.paused) {
            builder.setUsesChronometer(false)
                .setShowWhen(false)
                .setContentText(fmtElapsed)
        } else {
            builder.setUsesChronometer(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis() - elapsedMs)
            if (Recording.isMeeting) {
                builder.setContentText(AppLocale.string(this, R.string.meeting_notif_sub))
            }
        }
        return builder.build()
    }

    private fun refreshNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(Notifications.ID_RECORD, buildNotification())
    }

    private fun begin(meeting: Boolean) {
        if (Recording.recorder != null) {
            refreshNotification()
            return
        }
        Recording.isMeeting = meeting
        Recording.paused = false
        Recording.accumulatedMs = 0L
        Recording.startedAt = SystemClock.elapsedRealtime()

        val initialNotif = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(Notifications.ID_RECORD, initialNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(Notifications.ID_RECORD, initialNotif)
        }

        val f = App.instance.repo.newFile("aac")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44_100)
            // Slightly more compact bitrate for multi-hour meetings (64 kbps mono AAC is crystal-clear speech, ~28 MB/hour)
            r.setAudioEncodingBitRate(if (meeting) 64_000 else 96_000)
            r.setAudioChannels(1)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
        } catch (_: Exception) {
            r.release()
            f.delete()
            Recording.isMeeting = false
            stopSelf()
            return
        }
        Recording.recorder = r
        Recording.file = f
        Recording.startedAt = SystemClock.elapsedRealtime()
        Recording.accumulatedMs = 0L
        Recording.paused = false
        Recording.marks.clear()
        Recording.active = true
        refreshNotification()
    }

    companion object {
        const val START = "start"
        const val START_MEETING = "start_meeting"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val STOP = "stop"
        const val MARK = "mark"
    }
}
