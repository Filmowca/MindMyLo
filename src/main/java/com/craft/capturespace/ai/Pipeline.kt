package com.craft.capturespace.ai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Base64
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.data.Card
import com.craft.capturespace.data.Detail
import com.craft.capturespace.data.Json
import com.craft.capturespace.data.Meta
import com.craft.capturespace.data.Notifications
import com.craft.capturespace.data.Status
import com.craft.capturespace.data.Suggestion
import com.craft.capturespace.data.TYPE_IMAGE
import com.craft.capturespace.data.TYPE_NOTE
import com.craft.capturespace.data.TYPE_VOICE
import com.craft.capturespace.widget.MindMyloWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Values the pipeline works with; see MECHANICS.md for where each comes from. */
object Limits {
    const val MIN_AUDIO_MS = 2_000L          // "Audio is too short to generate summary"
    const val MAX_AUDIO_BYTES = 18L * 1024 * 1024 // inline request limit of the AI service
    const val IMAGE_MAX_PX = 1600
    const val RELATED_MIN = 0.62f
    const val SUGGEST_ADD_MIN = 0.72f
    const val SUGGEST_CREATE_MIN = 0.72f
    const val SUGGEST_CREATE_COUNT = 2
    const val SEARCH_MIN = 0.50f
    const val SMART_COLLECTION_MIN = 0.55f
    /** Length of a key moment after its mark (original: Flip2RecordEngine.getTranscriptsAtKeyTimestamps). */
    const val KEY_MOMENT_WINDOW_MS = 30_000L
}

/**
 * Key-moment ranges from the marks, by the original's rule: a range runs from a mark to
 * min(mark + 30 s, duration); a later mark at or before the current end extends it, otherwise
 * a new range starts.
 */
fun keyMomentWindows(marks: List<Long>, durationMs: Long): List<Pair<Long, Long>> {
    val end = { k: Long -> if (durationMs > 0) minOf(k + Limits.KEY_MOMENT_WINDOW_MS, durationMs) else k + Limits.KEY_MOMENT_WINDOW_MS }
    val out = ArrayList<Pair<Long, Long>>()
    var start = -1L; var stop = -1L
    for (k in marks.sorted()) {
        if (start < 0) { start = k; stop = end(k) }
        else if (k <= stop) stop = end(k)
        else { out.add(start to stop); start = k; stop = end(k) }
    }
    if (start >= 0) out.add(start to stop)
    return out
}

/**
 * Capture -> understand -> organise:
 * saves captures immediately and analyses them offline in the user's selected language into a
 * concise title, 3-4 concrete bullet points, tags, key details, and actionable tasks/events.
 */
object Pipeline {
    data class ProgressInfo(val stage: String, val done: Int, val total: Int)

    private val running = mutableSetOf<Long>()
    private val again = mutableSetOf<Long>()
    private val revision = java.util.concurrent.ConcurrentHashMap<Long, Int>()
    /** Live progress for long chunked meeting transcriptions and Map-Reduce summarisation. */
    val progress = MutableStateFlow<Map<Long, ProgressInfo>>(emptyMap())

    private fun setProgress(id: Long, stage: String, done: Int, total: Int) {
        synchronized(progress) {
            progress.value = progress.value + (id to ProgressInfo(stage, done.coerceAtLeast(1), total.coerceAtLeast(1)))
        }
    }

    private fun clearProgress(id: Long) {
        synchronized(progress) {
            if (id in progress.value) progress.value = progress.value - id
        }
    }

    fun enqueue(ctx: Context, id: Long) {
        App.instance.scope.launch { process(ctx.applicationContext, id) }
    }

    fun reanalyse(ctx: Context, id: Long, delayMs: Long = 0) {
        val app = App.instance
        val rev = revision.merge(id, 1, Int::plus)!!
        app.scope.launch {
            if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
            if (revision[id] != rev) return@launch
            val c = app.repo.card(id) ?: return@launch
            val hasNotes = c.status in setOf(Status.DONE, Status.UPDATING) && (c.summary.isNotBlank() || c.details.isNotEmpty() || c.title.isNotBlank())
            app.repo.setStatus(id, if (hasNotes) Status.UPDATING else Status.PENDING)
            val busy = synchronized(running) { (id in running).also { if (it) again.add(id) } }
            if (!busy) process(ctx.applicationContext, id)
        }
    }

    suspend fun resumePending(ctx: Context) {
        val repo = App.instance.repo
        repo.cardsWithStatus(Status.PENDING, Status.PROCESSING, Status.UPDATING, Status.OFFLINE).forEach { process(ctx, it.id) }
        if (LocalAi.ready) repo.cardsWithStatus(Status.NO_KEY).forEach { process(ctx, it.id) }
    }

    fun process(ctx: Context, id: Long) {
        synchronized(running) { if (!running.add(id)) return }
        try {
            do {
                synchronized(running) { again.remove(id) }
                run(ctx, id)
            } while (synchronized(running) { again.remove(id) })
        } finally {
            synchronized(running) { running.remove(id); again.remove(id) }
        }
    }

    private fun run(ctx: Context, id: Long) {
        val app = App.instance
        val repo = app.repo
        val card = repo.card(id) ?: return
        if (card.deletedAt != null) return
        val rev = revision[id]
        val updating = card.status == Status.UPDATING
        if (!LocalAi.ready) {
            if (updating) repo.setStatus(id, Status.DONE, AppLocale.string(ctx, R.string.err_update_prefix, LocalAi.statusLine))
            else repo.setStatus(id, Status.NO_KEY, LocalAi.statusLine)
            return
        }
        if (!updating) repo.setStatus(id, Status.PROCESSING)
        val isMeetingCard = Meta.isMeeting(card.meta)
        val limitMs = when {
            isMeetingCard || (card.type == TYPE_VOICE && card.durationMs >= 4 * 60_000L) -> 90 * 60_000L
            card.type == TYPE_VOICE -> 25 * 60_000L
            card.type == TYPE_IMAGE -> 6 * 60_000L
            else -> 12 * 60_000L
        }
        val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
        current = id
        val dog = app.scope.launch { kotlinx.coroutines.delay(limitMs); timedOut.set(true); LocalAi.cancel() }
        val fail: (String, Boolean) -> Unit = { raw, offline ->
            val msg = when {
                synchronized(stopped) { stopped.remove(id) } -> AppLocale.string(ctx, R.string.err_stopped_retry)
                timedOut.get() -> AppLocale.string(ctx, R.string.err_timeout_min, (limitMs / 60_000).toInt())
                else -> raw
            }
            when {
                revision[id] != rev -> {}
                updating -> repo.setStatus(id, Status.DONE, AppLocale.string(ctx, R.string.err_update_prefix, msg))
                else -> repo.setStatus(id, if (offline) Status.OFFLINE else Status.FAILED, msg)
            }
        }
        try {
            val lang = activeAiLang()
            var transcript: LocalAi.Transcript? = null
            val ask: (String) -> String = when (card.type) {
                TYPE_IMAGE -> {
                    val path = card.file ?: throw AiException(AppLocale.string(ctx, R.string.err_missing_image))
                    val detail = (card.mime ?: "").contains("png") || card.sourceApp != null
                    val spoken = card.audio?.let { File(it) }?.takeIf { it.exists() && card.audioMs >= Limits.MIN_AUDIO_MS }?.let { a ->
                        LocalAi.transcribeAudio(ctx, a.path, whisperLanguage()).takeIf { it.text.isNotBlank() }
                    }
                    transcript = spoken
                    val (rgb, w, h) = loadRgb(path, if (detail) ImagePolicy.DETAIL_SIDE else ImagePolicy.DEFAULT_SIDE)
                    val p = imagePrompt(card, lang) + (spoken?.let {
                        "\nThe user attached a spoken voice note to this image (auto-transcript): \"${it.text.take(3000)}\"\n" +
                            "Use these spoken words when extracting the short title, 3-4 summary bullet points and tasks in ${lang.englishName}."
                    } ?: "");
                    { extra -> LocalAi.analyseImage(ctx, systemPrompt(lang), p + extra, rgb, w, h, NotesGrammar.MAX_TOKENS, grammar = NotesGrammar.build(false)) }
                }
                TYPE_VOICE -> {
                    val f = File(card.file ?: throw AiException(AppLocale.string(ctx, R.string.err_missing_audio)))
                    if (!f.exists()) throw AiException(AppLocale.string(ctx, R.string.err_missing_audio))
                    if (card.durationMs in 1 until Limits.MIN_AUDIO_MS) throw AiException(AppLocale.string(ctx, R.string.err_audio_too_short))
                    val useChunked = isMeetingCard || card.durationMs >= 180_000L || f.length() >= 1_800_000L
                    val t = if (useChunked) {
                        LocalAi.transcribeAudioChunked(
                            ctx = ctx,
                            path = f.path,
                            durationMs = card.durationMs,
                            language = whisperLanguage(),
                            checkCancel = { stopCheck(ctx, id, timedOut) },
                            onProgress = { done, total -> setProgress(id, "transcribing", done, total) },
                        )
                    } else {
                        val speech = SpeechCheck.check(f.path)
                        if (speech != null && !speech.speech) throw AiException(AppLocale.string(ctx, R.string.no_speech_detected))
                        LocalAi.transcribeAudio(ctx, f.path, whisperLanguage())
                    }
                    if (t.text.isBlank()) throw AiException(AppLocale.string(ctx, R.string.err_no_speech_recognised))
                    transcript = t
                    if (isMeetingCard || t.text.length > 6_500) {
                        val condensed = mapMeetingTranscript(ctx, t.text, lang, id, timedOut)
                        val p = meetingMinutesPrompt(card, condensed, lang);
                        { extra -> LocalAi.summariseText(ctx, systemPrompt(lang), p + extra, NotesGrammar.MAX_TOKENS, grammar = NotesGrammar.build(true)) }
                    } else {
                        val p = voicePrompt(card, t.text, lang);
                        { extra -> LocalAi.summariseText(ctx, systemPrompt(lang), p + extra, NotesGrammar.MAX_TOKENS, grammar = NotesGrammar.build(true)) }
                    }
                }
                else -> {
                    if (card.note.isBlank()) throw AiException(AppLocale.string(ctx, R.string.err_nothing_to_analyse))
                    val link = Meta.link(card.meta)
                    val picture = link?.takeIf { it.ok }?.image?.let { File(it) }?.takeIf { it.exists() }
                    when {
                        link != null && link.kind == "AI chat" && link.description == null &&
                            card.note.trim().let { it == link.url || it == link.finalUrl } -> {
                            { _ -> JSONObject().put("title", linkLabel(link)).put("summary", "").toString() }
                        }
                        link != null && picture != null -> {
                            val (rgb, w, h) = loadRgb(picture.path, if (link.kind == "AI chat") ImagePolicy.DETAIL_SIDE else ImagePolicy.DEFAULT_SIDE)
                            val p = linkPrompt(card, link, true, lang);
                            { extra -> LocalAi.analyseImage(ctx, systemPrompt(lang), p + extra, rgb, w, h, NotesGrammar.MAX_TOKENS, grammar = NotesGrammar.build(false)) }
                        }
                        link != null && card.note.trim().let { it == link.url || it == link.finalUrl } &&
                            (!link.ok || (link.kind == "AI chat" && link.description == null)) -> {
                            { _ -> JSONObject().put("title", linkLabel(link)).put("summary", "").toString() }
                        }
                        link != null -> {
                            val p = linkPrompt(card, link, false, lang);
                            { extra -> LocalAi.summariseText(ctx, systemPrompt(lang), p + extra, NotesGrammar.MAX_TOKENS, grammar = NotesGrammar.build(false)) }
                        }
                        else -> {
                            val digest = digest(ctx, card.note, lang) { stopCheck(ctx, id, timedOut) }
                            val notes = { body: String, extra: String ->
                                LocalAi.summariseText(ctx, systemPrompt(lang), notePrompt(card, body, digest.second, lang) + extra, NotesGrammar.MAX_TOKENS, grammar = NotesGrammar.build(false))
                            };
                            { extra ->
                                try { notes(digest.first, extra) } catch (e: AiException) {
                                    if (!e.userMessage.contains("too long", true) && !e.userMessage.contains("za długi", true)) throw e
                                    notes(digest.first.take(digest.first.length / 2) + "\n[Truncated to fit model window.]", extra)
                                }
                            }
                        }
                    }
                }
            }
            var raw = ask("")
            var o = parseNotes(raw)
            if (o == null) {
                raw = ask("\nYour previous reply was not valid JSON. Reply with ONLY one valid JSON object in ${lang.englishName}, with no extra text.")
                o = parseNotes(raw)
            }
            if (o == null) {
                o = JSONObject().put("title", "").put("summary", raw.take(4000)).put("format_note", "unrecognised")
            }
            transcript?.let { o.put("transcript", it.text); if (o.optString("language").isBlank()) o.put("language", it.language) }
            if (revision[id] != rev) return
            val now = repo.card(id) ?: return
            if (now.deletedAt != null) return
            save(ctx, card.copy(userTitle = now.userTitle, title = now.title), o)
        } catch (e: AiException) {
            fail(e.userMessage, e.offline)
        } catch (e: OutOfMemoryError) {
            fail(AppLocale.string(ctx, R.string.err_oom), false)
        } catch (e: Exception) {
            val detail = e.javaClass.simpleName + (e.message?.takeIf { it.isNotBlank() }?.let { ": " + it.take(120) } ?: "")
            fail(AppLocale.string(ctx, R.string.err_analysis_failed, detail), false)
        } finally {
            clearProgress(id)
            dog.cancel(); current = 0L
            synchronized(stopped) { stopped.remove(id) }
        }
    }

    @Volatile private var current = 0L
    private val stopped = mutableSetOf<Long>()

    fun analysing(): Long = current

    fun stop(id: Long) {
        if (current != id) return
        synchronized(stopped) { stopped.add(id) }
        LocalAi.cancel()
    }

    private fun stopCheck(ctx: Context, id: Long, timedOut: java.util.concurrent.atomic.AtomicBoolean) {
        if (timedOut.get() || synchronized(stopped) { id in stopped }) throw AiException(AppLocale.string(ctx, R.string.err_cancelled))
    }

    private fun digest(ctx: Context, text: String, lang: AiLangSpec, check: () -> Unit): Pair<String, Boolean> {
        val t = text.trim()
        if (t.length <= DIGEST_SINGLE) return t to false
        val headEnd = t.lastIndexOf("\n\n", DIGEST_HEAD).takeIf { it > DIGEST_HEAD / 2 } ?: DIGEST_HEAD
        val head = t.substring(0, headEnd).trim()
        val parts = Chunker.split(t.substring(headEnd), 3_000)
        val pick = if (parts.size <= DIGEST_PARTS) parts.indices.toList()
            else (0 until DIGEST_PARTS).map { (it * (parts.size - 1).toDouble() / (DIGEST_PARTS - 1)).toInt() }.distinct()
        val sb = StringBuilder("Document beginning:\n").append(head).append("\n\nLater section summaries:\n")
        val t0 = android.os.SystemClock.elapsedRealtime()
        var read = 0
        for (i in pick) {
            check()
            if (android.os.SystemClock.elapsedRealtime() - t0 > DIGEST_BUDGET_MS) break
            val s = LocalAi.summariseText(
                ctx,
                systemPrompt(lang),
                "Summarise this section of a longer document in 2-3 factual sentences in ${lang.englishName}. Keep names, dates, numbers and decisions; add nothing.\n\"\"\"\n${parts[i]}\n\"\"\"",
                180,
            )
            sb.append("Part ${i + 2} of ${parts.size + 1}: ").append(NotesCleaner.text(s).take(600)).append('\n')
            read++
        }
        if (read < parts.size) sb.append("(Long document: covers beginning and $read of ${parts.size} later sections.)\n")
        return sb.toString() to true
    }

    private const val DIGEST_SINGLE = 6_000
    private const val DIGEST_HEAD = 2_400
    private const val DIGEST_PARTS = 5
    private const val DIGEST_BUDGET_MS = 5 * 60_000L

    /** Resolves Whisper speech recognition language ("auto", app language, or explicit code). */
    private fun whisperLanguage(): String = AppLocale.resolveWhisperLanguage()

    internal fun parseNotes(text: String): JSONObject? {
        val t = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = t.indexOf('{'); val end = t.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            JSONObject(t.substring(start, end + 1)).takeIf { it.optString("title").isNotBlank() || it.optString("summary").isNotBlank() }
        } catch (_: Exception) { null }
    }

    private fun save(ctx: Context, card: Card, o: JSONObject) {
        val repo = App.instance.repo
        val activeLoc = AppLocale.activeLocale()
        val placeLabel = AppLocale.string(ctx, R.string.detail_place)
        val dateLabel = AppLocale.string(ctx, R.string.detail_date)
        val details = o.optJSONArray("details").objects().mapNotNull {
            val l = it.optString("label").trim(); val v = it.optString("value").trim()
            if (l.isEmpty() || v.isEmpty()) null else Detail(l, v)
        }.toMutableList()
        PlaceFinder.find(card.note + "\n" + o.optString("transcript")).forEach { p -> if (details.none { it.value.equals(p, true) }) details += Detail(placeLabel, p) }
        o.optJSONArray("places").strings().forEach { p -> if (details.none { it.value.equals(p, true) || it.value.contains(p, true) }) details += Detail(placeLabel, p) }
        run {
            val now = LocalDateTime.now()
            val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", activeLoc)
            val dayOf = { v: String -> WhenFinder.find(v, now, 1).firstOrNull()?.date }
            val isoDay = Regex("""^\d{4}-\d{2}-\d{2}(T\d{2}:\d{2})?$""")
            details.removeAll { d -> isoDay.matches(d.value.trim()) && details.any { o2 -> o2 !== d && !isoDay.matches(o2.value.trim()) && dayOf(o2.value) == dayOf(d.value) } }
            details.replaceAll { d -> if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(d.value.trim())) runCatching { d.copy(value = LocalDate.parse(d.value.trim()).format(fmt)) }.getOrDefault(d) else d }
            DateFinder.find(card.note.take(20_000) + "\n" + o.optString("transcript")).forEach { iso ->
                val day = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return@forEach
                if (details.none { dayOf(it.value) == day }) details += Detail(dateLabel, day.format(fmt))
            }
        }
        if (o.has("format_note")) details += Detail(AppLocale.string(ctx, R.string.detail_note), AppLocale.string(ctx, R.string.detail_format_unrecognised))
        run {
            val promptClock = Regex("""(?i)(monday|tuesday|wednesday|thursday|friday|saturday|sunday|poniedziałek|wtorek|środa|czwartek|piątek|sobota|niedziela) \d{4}-\d{2}-\d{2} \d{2}:\d{2}""")
            val todayIso = LocalDate.now().toString()
            val promptDay = Regex("""(?i)^((monday|tuesday|wednesday|thursday|friday|saturday|sunday|poniedziałek|wtorek|środa|czwartek|piątek|sobota|niedziela),?\s+)?${Regex.escape(todayIso)}(\s+\d{2}:\d{2})?(\s+\S+)?$""")
            val todayText = Regex("""(?i)^(today is\s+|dzisiaj jest\s+)?""" + Regex.escape(today()) + """\.?$""")
            details.removeAll { promptClock.containsMatchIn(it.value) || promptDay.matches(it.value.trim()) || todayText.matches(it.value.trim()) }
            details.replaceAll { d -> d.copy(label = d.label.replaceFirstChar { it.titlecase(activeLoc) }) }
            val langWords = setOf("language", "język", "sprache", "idioma", "langue", "мова")
            details.removeAll { it.label.lowercase(Locale.ROOT) in langWords }
            val keep = details.filter { d ->
                details.none { o2 -> o2 !== d && o2.label.equals(d.label, true) && o2.value.length > d.value.length && o2.value.contains(d.value, true) }
            }.distinctBy { it.label.lowercase(Locale.ROOT) + "\u0000" + it.value.lowercase(Locale.ROOT) }
            details.clear(); details.addAll(NotesCleaner.details(keep))
        }
        val link = Meta.link(card.meta)
        val doc = Meta.doc(card.meta)
        run {
            val source = TextSearch.normalise(listOfNotNull(card.note, o.optString("transcript"), card.title.takeIf { card.userTitle }, link?.title, link?.description, link?.author, link?.site, link?.host).joinToString(" "))
            val who = Regex("""(?i)^(user|username|user name|account|handle|platform|app|author|creator|channel|poster|posted by|uploader|site|website|source|użytkownik|konto|profil|platforma|aplikacja|autor|twórca|kanał|strona|witryna|źródło|benutzer|autor|quelle|usuario|sitio|fuente|utilisateur|auteur|користувач|джерело)$""")
            details.removeAll { who.matches(it.label.trim()) && !source.contains(TextSearch.normalise(it.value)) }
        }
        val known = ArrayList<Detail>()
        doc?.let { d ->
            known += Detail(AppLocale.string(ctx, R.string.detail_file), d.label)
            d.pages?.let {
                val uLabel = when (d.unit) {
                    "slides" -> AppLocale.string(ctx, R.string.detail_slides)
                    "sheets" -> AppLocale.string(ctx, R.string.detail_sheets)
                    else -> AppLocale.string(ctx, R.string.detail_pages)
                }
                known += Detail(uLabel, it.toString())
            }
        }
        if (card.type == TYPE_IMAGE) card.file?.let { PhotoInfo.read(it) }?.let { p ->
            p.taken?.let { known += Detail(AppLocale.string(ctx, R.string.detail_taken), PhotoInfo.takenText(it)) }
            if (p.hasLocation) known += Detail(AppLocale.string(ctx, R.string.detail_location), PhotoInfo.coords(p.lat!!, p.lon!!))
            p.camera?.let { known += Detail(AppLocale.string(ctx, R.string.detail_camera), it) }
        }
        link?.let { l ->
            known += Detail(AppLocale.string(ctx, R.string.detail_link), l.host)
            if (l.ok) {
                l.site?.let { known += Detail(AppLocale.string(ctx, R.string.detail_site), it) }
                l.author?.let { known += Detail(AppLocale.string(ctx, R.string.detail_author), it) }
            }
        }
        details.removeAll { d -> known.any { it.label.equals(d.label, true) } }
        details.addAll(0, known)
        details.replaceAll { d -> if (d.value.length <= 90) d else d.copy(value = d.value.take(90).substringBeforeLast(' ').trimEnd(',', ';') + "…") }
        while (details.size > 10) details.removeAt(details.lastIndex)

        val rawActions = NotesCleaner.lines(o.optJSONArray("action_items").strings())
        val taskObjs = o.optJSONArray("tasks").objects()
        val taskTitles = taskObjs.map { NotesCleaner.text(it.optString("title")) }.filter { it.isNotEmpty() && !NotesCleaner.isFiller(it) }
        val actions = (rawActions + taskTitles).distinctBy { TextSearch.normalise(it) }
        val highlights = NotesCleaner.lines(o.optJSONArray("highlights").strings()).take(4)

        val v = ContentValues().apply {
            val pageTitle = link?.takeIf { it.ok }?.title?.takeIf { it.length in 3..90 }
            val modelTitle = NotesCleaner.text(o.optString("title")).trimEnd('.').takeUnless { t ->
                link != null && (t.equals(link.site, true) || t.equals(link.host, true))
            } ?: ""
            if (!card.userTitle) put("title", (doc?.title ?: pageTitle ?: modelTitle).ifBlank {
                doc?.title ?: link?.title ?: doc?.name?.substringBeforeLast('.') ?: link?.let { linkLabel(it) } ?: ""
            }.take(120))

            val said = NotesCleaner.text(o.optString("summary")).takeUnless {
                link?.kind == "AI chat" && Regex("""(?i)\bchat interface\b|\bfirst message\b|\bhosted on\b|\bchat (page|window|screen)\b|\binterfejs czatu\b""").containsMatchIn(it)
            } ?: ""
            val narrates = Regex("""(?i)\b(shared?|shares|sharing|udostępnił|udostępniono)\b.{0,40}\blink\b|\ba link to\b|^(the )?(user|person|użytkownik)\b""").containsMatchIn(said)
            val postText = link?.takeIf { it.ok && it.site in setOf("X", "Threads", "Instagram", "Facebook") }?.description
                ?.takeIf { it.length >= 3 }?.let { if (it.length <= 240) it else it.take(240).substringBeforeLast(' ') + "…" }

            val rawLines = said.lines()
                .flatMap { line -> if (line.contains(" • ")) line.split(" • ") else listOf(line) }
                .map { it.trim().removePrefix("•").removePrefix("-").removePrefix("*").replace(Regex("^\\d+[.)]\\s*"), "").trim() }
                .let { NotesCleaner.lines(it) }
            val bullets = when {
                rawLines.size in 2..4 -> rawLines
                highlights.size >= 2 -> highlights
                rawLines.size > 4 -> rawLines.take(4)
                highlights.size == 1 && rawLines.size == 1 && TextSearch.normalise(highlights[0]) != TextSearch.normalise(rawLines[0]) ->
                    listOf(rawLines[0], highlights[0])
                highlights.isNotEmpty() -> highlights
                else -> rawLines
            }
            val isMeeting = Meta.isMeeting(card.meta)
            val parsedTopics = NotesCleaner.lines(o.optJSONArray("topics").strings(), dropFiller = false)
            val parsedMoments = NotesCleaner.lines(o.optJSONArray("key_moments").strings())
                .filter { m -> bullets.none { b -> TextSearch.normalise(b) == TextSearch.normalise(m) } }

            val structuredSummary = if (isMeeting) {
                buildMeetingMinutesSummary(
                    ctx = ctx,
                    topics = parsedTopics.ifEmpty { bullets.take(3) },
                    decisions = parsedMoments.ifEmpty { bullets },
                    actions = actions,
                )
            } else {
                when {
                    bullets.size >= 2 -> bullets.take(4).joinToString("\n") { "• $it" }
                    bullets.size == 1 -> "• ${bullets[0]}"
                    else -> said
                }
            }

            val normalizedTags = NotesCleaner.lines(o.optJSONArray("tags").strings(), dropFiller = false)
                .map { raw ->
                    raw.removePrefix("#").trim()
                        .split(Regex("\\s+")).take(2).joinToString("") { w ->
                            w.replaceFirstChar { ch -> ch.titlecase(activeLoc) }
                        }
                }
                .filter { it.length in 2..22 }
                .distinctBy { it.lowercase(activeLoc) }
                .toMutableList()
            if (isMeeting && normalizedTags.none { it.equals(activeAiLang().meetingTag, ignoreCase = true) }) {
                normalizedTags.add(0, activeAiLang().meetingTag)
            }

            put("summary", postText ?: if (narrates && link?.ok == true) (link.description?.take(240) ?: link.title ?: structuredSummary) else structuredSummary)
            put("tags", Json.strings(normalizedTags.take(3)))
            put("details", Json.details(details))
            put("actions", Json.strings(actions))
            if (card.type == TYPE_VOICE) {
                put("transcript", o.optString("transcript").trim())
                put("topics", Json.strings(parsedTopics))
                put("key_moments", Json.strings(parsedMoments))
            } else {
                put("key_moments", Json.strings(emptyList()))
            }
            put("status", Status.DONE)
            putNull("error")
        }
        repo.update(card.id, v)

        repo.deleteItemsForCard(card.id)
        val zone = ZoneId.systemDefault()
        val check = DateCheck.forCard(card, o.optString("transcript"), zone)
        val seen = HashSet<String>()
        taskObjs.forEach { t ->
            val title = NotesCleaner.text(itOrTitle(t))
            if (title.isEmpty() || NotesCleaner.isFiller(title) || !seen.add("task:" + TextSearch.normalise(title))) return@forEach
            val due = check.task(t.optString("due"))
            repo.addItem("task", title, due?.first, null, due?.second ?: false, cardId = card.id, suggested = true)
        }
        rawActions.forEach { a ->
            if (a.isEmpty() || NotesCleaner.isFiller(a) || !seen.add("task:" + TextSearch.normalise(a))) return@forEach
            repo.addItem("task", a, null, null, false, cardId = card.id, suggested = true)
        }
        o.optJSONArray("events").objects().forEach { e ->
            val title = NotesCleaner.text(e.optString("title"))
            if (title.isEmpty() || !seen.add("event:" + TextSearch.normalise(title))) return@forEach
            val start = check.event(e.optString("start"))
            val end = parseWhen(e.optString("end"), zone)?.takeIf { start != null && !start.second }
            val allDay = start?.second ?: false
            val endMs = end?.first?.takeIf { s -> start == null || s > start.first }
            repo.addItem("event", title, start?.first, endMs, allDay, e.optString("location").trim(), card.id, suggested = true)
        }

        MindMyloWidgetProvider.refreshAll(ctx)
        repo.card(card.id)?.let { Notifications.ready(ctx, it) }
    }

    private fun buildMeetingMinutesSummary(
        ctx: Context,
        topics: List<String>,
        decisions: List<String>,
        actions: List<String>,
    ): String = buildString {
        val topicsHdr = AppLocale.string(ctx, R.string.meeting_sec_topics)
        val decisionsHdr = AppLocale.string(ctx, R.string.meeting_sec_decisions)
        val actionsHdr = AppLocale.string(ctx, R.string.meeting_sec_actions)

        if (topics.isNotEmpty()) {
            append("📌 ").append(topicsHdr).append(":\n")
            topics.take(5).forEach { append("• ").append(it).append('\n') }
        }
        if (decisions.isNotEmpty()) {
            if (isNotEmpty()) append('\n')
            append("🤝 ").append(decisionsHdr).append(":\n")
            decisions.take(5).forEach { append("• ").append(it).append('\n') }
        }
        if (actions.isNotEmpty()) {
            if (isNotEmpty()) append('\n')
            append("✅ ").append(actionsHdr).append(":\n")
            actions.take(6).forEach { append("• ").append(it).append('\n') }
        }
    }.trim()

    /**
     * Map-Reduce Phase 1 (Map): condenses a multi-chunk meeting transcript segment by segment
     * so Qwen's context window never overflows even on 1–3 hour meetings.
     */
    private fun mapMeetingTranscript(
        ctx: Context,
        transcript: String,
        lang: AiLangSpec,
        cardId: Long,
        timedOut: java.util.concurrent.atomic.AtomicBoolean,
    ): String {
        val clean = transcript.trim()
        if (clean.length <= 5_200) {
            setProgress(cardId, "summarising", 1, 1)
            return clean
        }
        val chunks = Chunker.split(clean, 3_200)
        val sb = StringBuilder()
        for ((idx, chunk) in chunks.withIndex()) {
            stopCheck(ctx, cardId, timedOut)
            setProgress(cardId, "summarising", idx + 1, chunks.size + 1)
            val partNote = LocalAi.summariseText(
                ctx,
                systemPrompt(lang),
                "Summarise segment ${idx + 1}/${chunks.size} of a meeting transcript in ${lang.englishName} (${lang.nativeDirective}). " +
                    "Write 3-4 short factual bullet points keeping main topics, concrete decisions agreed, names, dates, numbers and tasks/action items. Invent nothing.\n" +
                    "\"\"\"\n$chunk\n\"\"\"",
                220,
            )
            sb.append("--- Segment ${idx + 1}/${chunks.size} ---\n")
                .append(NotesCleaner.text(partNote).take(700))
                .append("\n\n")
        }
        setProgress(cardId, "summarising", chunks.size + 1, chunks.size + 1)
        return sb.toString().take(8_500)
    }

    private fun meetingMinutesPrompt(card: Card, condensedTranscript: String, lang: AiLangSpec): String {
        val fmt = { ms: Long -> "%d:%02d".format(ms / 60000, (ms / 1000) % 60) }
        val windows = keyMomentWindows(card.marks, card.durationMs)
        val marks = if (windows.isEmpty()) "" else
            "\nImportant flagged timestamps: " + windows.joinToString(", ") { (a, b) -> "${fmt(a)}-${fmt(b)}" } + "."
        return """This is a meeting recording transcript / multi-part meeting digest.
Generate structured Meeting Minutes (Protokół ze spotkania) strictly in ${lang.englishName}:
1) "title": concise meeting title in ${lang.englishName} (2-5 words).
2) "topics": list of 2-5 MAIN TOPICS discussed in ${lang.englishName} (short phrases).
3) "key_moments": list of concrete DECISIONS MADE & key agreements in ${lang.englishName} (1 short sentence each).$marks
4) "summary": 3-4 key executive bullet points in ${lang.englishName}, each starting with "• ".
5) "action_items" & "tasks": concrete ACTION ITEMS / tasks agreed during the meeting in ${lang.englishName} (or [] if none).
""" + "\"\"\"\n${condensedTranscript.take(8_500)}\n\"\"\"\n" + common(card, lang, source = card.note + "\n" + condensedTranscript)
    }

    private fun itOrTitle(t: JSONObject): String = t.optString("title")

    @Suppress("unused")
    private fun suggest(cardId: Long, emb: FloatArray, hint: String): Suggestion? {
        val repo = App.instance.repo
        if (repo.cardCollectionIds(cardId).isNotEmpty()) return null
        val all = repo.embeddings().toMap()
        var best: Pair<Long, Float>? = null
        var bestName = ""
        for (col in repo.collections()) {
            val vecs = repo.collectionCards(col.id).mapNotNull { all[it.id] }
            val c = Similarity.centroid(vecs) ?: continue
            val s = Similarity.cosine(emb, c)
            if (best == null || s > best.second) { best = col.id to s; bestName = col.name }
        }
        if (best != null && best.second >= Limits.SUGGEST_ADD_MIN) return Suggestion("add", best.first, bestName)
        if (hint.isNotEmpty() && repo.collections().none { it.name.equals(hint, true) }) {
            val similar = all.count { (id, v) -> id != cardId && Similarity.cosine(emb, v) >= Limits.SUGGEST_CREATE_MIN }
            if (similar >= Limits.SUGGEST_CREATE_COUNT) return Suggestion("create", 0, hint)
        }
        return null
    }

    // ---------- related captures, search, questions ----------

    fun related(card: Card, limit: Int = 4): List<Card> {
        val emb = card.embedding ?: return emptyList()
        val repo = App.instance.repo
        return repo.embeddings().asSequence()
            .filter { it.first != card.id }
            .map { it.first to Similarity.cosine(emb, it.second) }
            .filter { it.second >= Limits.RELATED_MIN }
            .sortedByDescending { it.second }
            .take(limit)
            .mapNotNull { repo.card(it.first) }
            .toList()
    }

    data class SearchResult(
        val cards: List<Card>,
        val answer: String?,
        val semantic: Boolean,
        val note: String?,
        val hits: Map<Long, TextSearch.Hit> = emptyMap(),
    )

    fun isQuestion(q: String): Boolean {
        val s = q.trim().lowercase(Locale.ROOT)
        if (s.endsWith("?") || s.startsWith("¿")) return true
        val words = listOf(
            // English
            "what", "when", "where", "who", "which", "how", "why", "did", "do", "does", "is", "are", "can", "should", "find me", "show me", "remind me",
            // Polish
            "co", "kiedy", "gdzie", "kto", "który", "która", "które", "jak", "jaki", "jaka", "jakie", "ile", "dlaczego", "czy", "o której", "znajdź", "pokaż", "przypomnij",
            // German
            "was", "wann", "wo", "wer", "wie", "warum", "welche", "welcher", "welches", "zeig", "finde",
            // Spanish
            "qué", "que", "cuándo", "cuando", "dónde", "donde", "quién", "cómo", "como", "por qué", "cuál", "muéstrame", "busca",
            // French
            "quel", "quelle", "quand", "où", "qui", "comment", "pourquoi", "combien", "est-ce", "montre", "trouve",
            // Ukrainian
            "що", "коли", "де", "хто", "як", "який", "яка", "які", "скільки", "чому", "чи", "знайди", "покажи", "нагадай",
        )
        return words.any { s.startsWith("$it ") }
    }

    fun search(query: String): SearchResult {
        val app = App.instance
        val repo = app.repo
        val q = query.trim()
        if (q.isEmpty()) return SearchResult(emptyList(), null, false, null)
        val cards = repo.cards()
        val colNames = repo.collections().associate { it.id to it.name }
        val hits = HashMap<Long, TextSearch.Hit>()
        val scored = cards.mapNotNull { c ->
            val h = TextSearch.match(q, searchFields(c, repo.cardCollectionIds(c.id).mapNotNull { colNames[it] })) ?: return@mapNotNull null
            hits[c.id] = h
            c to h.score
        }.sortedWith(compareByDescending<Pair<Card, Int>> { it.second }.thenByDescending { it.first.created })
            .map { it.first }
            .take(40)

        var answer: String? = null
        var shownNote: String? = null
        if (LocalAi.ready && isQuestion(q) && scored.isNotEmpty()) {
            answer = try {
                ask(q, scored.take(6))
            } catch (e: AiException) {
                shownNote = e.userMessage
                null
            }
        }
        return SearchResult(scored, answer, false, shownNote, hits)
    }

    /** Every text of a capture that search looks in, with localized field labels when running on device. */
    internal fun searchFields(c: Card, collections: List<String>): List<TextSearch.Field> = listOf(
        TextSearch.Field(AppLocale.stringOrFallback(R.string.search_field_title, "Title"), c.title, 60),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.search_field_summary, "Summary"), c.summary, 50),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.search_field_tags, "Tags"), c.tags.joinToString(", "), 45),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.section_your_note, "Your note"), if (c.type == TYPE_NOTE) "" else c.note, 40),
        TextSearch.Field(
            if (c.file != null && c.type == TYPE_NOTE) AppLocale.stringOrFallback(R.string.section_doc_text, "Document text")
            else AppLocale.stringOrFallback(R.string.search_field_text, "Text"),
            if (c.type == TYPE_NOTE) c.note else "",
            35,
        ),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.export_transcript, "Transcript"), c.transcript, 35),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.export_details, "Details"), c.details.joinToString("\n") { "${it.label}: ${it.value}" }, 30),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.section_key_points, "Key points"), (c.topics + c.keyMoments).joinToString("\n"), 25),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.nav_tasks, "Tasks"), c.actions.joinToString("\n"), 25),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.search_field_source, "Source"), listOfNotNull(c.sourceApp).joinToString(" "), 20),
        TextSearch.Field(AppLocale.stringOrFallback(R.string.search_field_collection, "Collection"), collections.joinToString(", "), 20),
    )

    private fun ask(question: String, cards: List<Card>): String {
        val lang = activeAiLang()
        val ctxText = buildString {
            cards.forEachIndexed { i, c ->
                append("[${i + 1}] ${c.displayTitle} (saved ${fmtDate(c.created)}, ${c.type})\n")
                if (c.summary.isNotBlank()) append("Summary: ${c.summary}\n")
                c.details.forEach { append("${it.label}: ${it.value}\n") }
                if (c.note.isNotBlank()) append("Note: ${c.note.take(1500)}\n")
                if (c.transcript.isNotBlank()) append("Transcript: ${c.transcript.take(2500)}\n")
                append('\n')
            }
        }
        val prompt = """Answer the user's question in ${lang.englishName} (${lang.nativeDirective}) ONLY using the saved notes below.
Keep your answer concise and factual (1-3 sentences). Cite used notes as [n].
If the saved notes do not contain the answer, state clearly in ${lang.englishName} that this information was not found in the saved notes.
Today is ${now()}.

Question: $question

Saved notes:
${ctxText.take(9000)}"""
        return LocalAi.summariseText(App.instance, systemPrompt(lang), prompt, 200, Sampling.TEXT_CARD).trim()
    }

    fun smartCollection(name: String): List<Card> {
        val terms = name.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.length > 2 }
        if (terms.isEmpty()) return emptyList()
        return App.instance.repo.cards()
            .filter { c -> val t = c.searchText.lowercase(Locale.ROOT); terms.any { t.contains(it) } }
            .take(24)
    }

    // ---------- dynamic multilingual prompts ----------

    private data class AiLangSpec(
        val code: String,
        val englishName: String,
        val nativeDirective: String,
        val detailExamples: String,
        val tagExamples: String,
        val meetingTag: String,
        val photoLabels: Triple<String, String, String>,
    )

    private fun activeAiLang(): AiLangSpec = when (AppLocale.activeCode()) {
        "pl" -> AiLangSpec(
            code = "pl",
            englishName = "Polish",
            nativeDirective = "ZAWSZE odpowiadaj wyłącznie w naturalnym, poprawnym języku polskim (wszystkie wartości tekstowe JSON muszą być po polsku, nawet gdy materiał źródłowy jest w innym języku).",
            detailExamples = "Data, Godzina, Miejsce, Kwota, Osoby, Telefon, Kod",
            tagExamples = "Praca, Dom, Pomysł, Zakupy, Spotkanie, Finanse, Zdrowie",
            meetingTag = "Spotkanie",
            photoLabels = Triple("Obiekty", "Osoby", "Miejsce"),
        )
        "de" -> AiLangSpec(
            code = "de",
            englishName = "German",
            nativeDirective = "Antworte IMMER ausschließlich auf natürlichem, korrektem Deutsch (alle JSON-Textwerte müssen auf Deutsch sein).",
            detailExamples = "Datum, Uhrzeit, Ort, Betrag, Personen, Telefon, Code",
            tagExamples = "Arbeit, Zuhause, Idee, Einkauf, Treffen, Finanzen, Gesundheit",
            meetingTag = "Treffen",
            photoLabels = Triple("Objekte", "Personen", "Ort"),
        )
        "es" -> AiLangSpec(
            code = "es",
            englishName = "Spanish",
            nativeDirective = "Responde SIEMPRE únicamente en español natural y claro (todos los valores de texto del JSON deben estar en español).",
            detailExamples = "Fecha, Hora, Lugar, Importe, Personas, Teléfono, Código",
            tagExamples = "Trabajo, Casa, Idea, Compras, Reunión, Finanzas, Salud",
            meetingTag = "Reunión",
            photoLabels = Triple("Objetos", "Personas", "Lugar"),
        )
        "fr" -> AiLangSpec(
            code = "fr",
            englishName = "French",
            nativeDirective = "Réponds TOUJOURS uniquement en français naturel et précis (toutes les valeurs texte du JSON doivent être en français).",
            detailExamples = "Date, Heure, Lieu, Montant, Personnes, Téléphone, Code",
            tagExamples = "Travail, Maison, Idée, Courses, Réunion, Finances, Santé",
            meetingTag = "Réunion",
            photoLabels = Triple("Objets", "Personnes", "Lieu"),
        )
        "uk" -> AiLangSpec(
            code = "uk",
            englishName = "Ukrainian",
            nativeDirective = "ЗАВЖДИ відповідай виключно природною українською мовою (усі текстові значення JSON мають бути українською).",
            detailExamples = "Дата, Час, Місце, Сума, Особи, Телефон, Код",
            tagExamples = "Робота, Дім, Ідея, Покупки, Зустріч, Фінанси, Здоров'я",
            meetingTag = "Зустріч",
            photoLabels = Triple("Об'єкти", "Особи", "Місце"),
        )
        else -> AiLangSpec(
            code = "en",
            englishName = "English",
            nativeDirective = "ALWAYS respond strictly in natural, concise English (all JSON text values must be in English).",
            detailExamples = "Date, Time, Place, Amount, People, Phone, Code",
            tagExamples = "Work, Home, Idea, Shopping, Meeting, Finance, Health",
            meetingTag = "Meeting",
            photoLabels = Triple("Objects", "People", "Place"),
        )
    }

    private fun systemPrompt(lang: AiLangSpec) =
        "You are an intelligent personal notes assistant running on-device. " +
            "${lang.nativeDirective} " +
            "Never rewrite a whole monologue or long source text. Instead, extract the essence in ${lang.englishName}: " +
            "a very short concrete title (2-5 words), a concise summary of 3-4 concrete bullet points, 1-2 short thematic category tags, and a list of actionable tasks/reminders if present. " +
            "State only facts present in the source — never invent dates, names, numbers or tasks. Leave empty (\"\" or []) rather than guessing."

    private fun today(): String =
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", AppLocale.activeLocale()))

    private fun now(): String =
        ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm z", AppLocale.activeLocale()))

    private fun dateHints(card: Card, text: String): String {
        if (text.isBlank()) return ""
        val now = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(card.created), ZoneId.systemDefault())
        val h = WhenFinder.hints(text, now)
        return if (h.isEmpty()) "" else "\nDates detected in content (use these exact ISO dates): $h."
    }

    private fun common(card: Card, lang: AiLangSpec, includeNote: Boolean = true, source: String = card.note) = """
(Reference date ONLY for resolving relative words like "tomorrow" or "Friday", do NOT treat as note content: today is ${today()}.)${dateHints(card, source)}
${lang.nativeDirective}
Reply with ONLY one single-line JSON object (no indentation, no markdown fences), with these exact keys in this exact order. When a fact is not in the source, leave it empty ("" or []) — never guess. Do NOT copy the whole monologue or source text.
- "title": very short, concrete title in ${lang.englishName} (2-5 words, no trailing period).
- "summary": concise summary in ${lang.englishName} formatted as 3-4 most important concrete bullet points separated by \n, each starting with "• " (e.g. "• First key point\n• Second key point\n• Third key point").
- "highlights": array of 3-4 short, concrete key points in ${lang.englishName} (no filler).
- "tags": 1-2 short, consistent single-word thematic tags in ${lang.englishName} without '#' (e.g. ${lang.tagExamples}).
- "details": key facts in ${lang.englishName} as {"label": ..., "value": ...} (e.g. ${lang.detailExamples}). Max 6 rows; omit empty values.
- "action_items": list of concrete reminders / to-do items in ${lang.englishName} (only if a task, request, deadline or reminder appears in the content; otherwise []).
- "tasks": those same concrete tasks/reminders in ${lang.englishName} as {"title": ..., "due": "yyyy-MM-ddTHH:mm" or "yyyy-MM-dd" or ""}; set "due" ONLY when a date/time is stated, else "". If no tasks, [].
- "events": scheduled meetings or events in ${lang.englishName} as {"title", "start", "end", "all_day", "location"}; only when a date is stated, else [].
- "places": places mentioned in the content (or []).
- "language": "${lang.code}".
""".trim() + (if (includeNote && card.note.isNotBlank()) "\nUser added note: \"${card.note.take(1500)}\"" else "") +
        (card.sourceApp?.let { "\nSaved from app: \"$it\"." } ?: "") +
        (if (card.userTitle && card.title.isNotBlank()) "\nThe user set the title of this note to \"${card.title.take(120)}\". " +
            "Keep \"title\" exact and align summary, tags and details in ${lang.englishName} with what is actually in the content." else "")

    private fun imagePrompt(card: Card, lang: AiLangSpec): String {
        val (objLbl, pplLbl, placeLbl) = lang.photoLabels
        return "This is a saved screenshot or photo. Read visible text carefully and describe in ${lang.englishName} ONLY what is actually shown.\n" +
            "If it is an app screen, system dialog or error message, describe what screen/message it shows rather than treating UI text as a personal fact.\n" +
            "For a photo, include in \"details\" rows for \"$objLbl\" (main visible items in ${lang.englishName}), " +
            "\"$pplLbl\" (general description in ${lang.englishName}, or a name ONLY if written in the image) " +
            "and \"$placeLbl\" (only if shown on a sign or landmark). Never guess anyone's identity.\n" +
            common(card, lang)
    }

    private fun notePrompt(card: Card, body: String, digest: Boolean, lang: AiLangSpec): String {
        val doc = Meta.doc(card.meta)
        val what = doc?.let { d ->
            "This is text extracted from a ${d.label} file" + (d.pages?.let { " (" + Meta.count(it, d.unit) + ")" } ?: "") +
                (d.name?.let { " named \"${it.take(120)}\"" } ?: "") + ". " +
                (d.title?.let { "Stored document title: \"${it.take(120)}\". " } ?: "Create a short concrete title in ${lang.englishName} from the content, not the filename. ") + "\n"
        } ?: "This is a text note saved by the user:\n"
        return what + (if (digest) "The document is long, so you are given its beginning and summaries of subsequent sections.\n" else "") +
            "Extract in ${lang.englishName} a very short concrete title, 3-4 concrete summary bullet points, and any actionable tasks/reminders.\n" +
            "\"\"\"\n$body\n\"\"\"\n" + common(card, lang, includeNote = false, source = body)
    }

    /** Localized fallback label for a shared link whose page could not be read. */
    internal fun linkLabel(l: Meta.Link): String {
        val h = l.host.lowercase(Locale.ROOT); val u = (l.finalUrl ?: l.url).lowercase(Locale.ROOT)
        if (l.kind == "AI chat") return l.title ?: AppLocale.stringOrFallback(R.string.link_label_shared_ai_fmt, "Shared ${l.site ?: "AI"} chat", l.site ?: "AI")
        return when {
            "instagram.com" in h -> if ("/reel" in u) AppLocale.stringOrFallback(R.string.link_label_ig_reel, "Instagram Reel") else AppLocale.stringOrFallback(R.string.link_label_ig_post, "Instagram post")
            h == "x.com" || "twitter.com" in h -> AppLocale.stringOrFallback(R.string.link_label_x_post, "Post on X")
            "facebook.com" in h || h == "fb.watch" -> if ("/reel" in u || "/watch" in u || "fb.watch" in h) AppLocale.stringOrFallback(R.string.link_label_fb_video, "Facebook video") else AppLocale.stringOrFallback(R.string.link_label_fb_post, "Facebook post")
            "tiktok.com" in h -> AppLocale.stringOrFallback(R.string.link_label_tiktok, "TikTok video")
            "threads.net" in h || "threads.com" in h -> AppLocale.stringOrFallback(R.string.link_label_threads, "Threads post")
            "linkedin.com" in h -> AppLocale.stringOrFallback(R.string.link_label_linkedin, "LinkedIn post")
            "reddit.com" in h -> AppLocale.stringOrFallback(R.string.link_label_reddit, "Reddit post")
            "youtube.com" in h || h == "youtu.be" -> AppLocale.stringOrFallback(R.string.link_label_youtube, "YouTube video")
            else -> AppLocale.stringOrFallback(R.string.link_label_from_fmt, "Link from ${l.host}", l.host)
        }
    }

    private fun linkPrompt(card: Card, l: Meta.Link, withPicture: Boolean, lang: AiLangSpec): String {
        val facts = listOfNotNull(
            l.site?.let { "Site: $it" },
            l.kind?.let { "Type: $it" },
            l.title?.let { "Title: $it" },
            l.author?.let { "Author: $it" },
            l.description?.let { "Description: ${it.take(900)}" },
        ).joinToString("\n")
        val page = if (l.ok && facts.isNotEmpty())
            "Public page preview metadata:\n$facts\n" +
                (if (withPicture && l.kind == "AI chat") "The image shows the first messages of this shared conversation (${l.site ?: "AI"}). " +
                    "Read the text in the image and summarise the topic in ${lang.englishName} in 3-4 concrete points. Do not describe the chat UI.\n"
                else if (withPicture) "The image is the preview thumbnail of this page or video.\n" else "")
        else "The page itself was not fetched (" + (l.message ?: "link previews off") + "). " +
            "You only have the shared text — do not guess what is behind the URL.\n"
        return "The user saved a link (${l.host}).\n" + page +
            "Shared text:\n\"\"\"\n${card.note.take(3000)}\n\"\"\"\n" +
            "Summarise in ${lang.englishName} what this link is about from the facts above. Describe the content directly (do not write \"The user shared a link\").\n" +
            common(card, lang, includeNote = false, source = card.note + "\n" + facts)
    }

    private fun voicePrompt(card: Card, transcript: String, lang: AiLangSpec): String {
        val fmt = { ms: Long -> "%d:%02d".format(ms / 60000, (ms / 1000) % 60) }
        val windows = keyMomentWindows(card.marks, card.durationMs)
        val marks = if (windows.isEmpty()) "" else
            "\nDuring recording, important moments were flagged at: " +
                windows.joinToString(", ") { (a, b) -> "${fmt(a)}-${fmt(b)}" } +
                ". Add one short sentence in ${lang.englishName} per flagged window in \"key_moments\"."
        return """This is an automatic speech-to-text transcript of a voice recording (may contain minor recognition errors).
Instead of rewriting the whole monologue, extract in ${lang.englishName} ONLY the concrete essentials:
1) a very short, concrete title in ${lang.englishName} (2-5 words),
2) a concise summary formatted as 3-4 most important concrete bullet points in ${lang.englishName},
3) a list of concrete reminders / action items in ${lang.englishName} (ONLY if tasks or reminders appear in the recording; otherwise []).
""" + "\"\"\"\n${transcript.take(9000)}\n\"\"\"\n" + """Also include:
- "topics": main topics discussed in ${lang.englishName} (1-3 words each).
- "key_moments": key moments worth remembering in ${lang.englishName}, one short sentence each.$marks
""" + common(card, lang, source = card.note + "\n" + transcript)
    }

    // ---------- helpers ----------

    internal class DateCheck(
        private val found: List<WhenFinder.Found>?, private val zone: ZoneId, private val pictureOnly: Boolean,
        private val captureDay: LocalDate? = null,
    ) {
        private fun ms(f: WhenFinder.Found) = parseWhen(f.toIso(), zone)

        private fun check(model: String, fillWhenEmpty: Boolean): Pair<Long, Boolean>? {
            val m = parseWhen(model, zone)
            if (found == null) return m?.takeIf { v ->
                captureDay == null || java.time.Instant.ofEpochMilli(v.first).atZone(zone).toLocalDate() != captureDay
            }
            val modelDate = model.trim().take(10).let { s -> runCatching { LocalDate.parse(s) }.getOrNull() }
            val match = found.firstOrNull { it.date == modelDate }
            return when {
                match != null -> if (m != null && m.second && match.time != null) ms(match) else m
                pictureOnly && m != null -> m
                found.size == 1 && (m != null || fillWhenEmpty) -> ms(found[0])
                else -> null
            }
        }

        fun event(model: String) = check(model, fillWhenEmpty = true)
        fun task(model: String) = check(model, fillWhenEmpty = false)

        companion object {
            fun forCard(card: Card, transcript: String, zone: ZoneId): DateCheck {
                val text = (card.note + "\n" + transcript).trim()
                val now = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(card.created), zone)
                return when {
                    card.type == TYPE_IMAGE && text.isEmpty() -> DateCheck(null, zone, true, now.toLocalDate())
                    else -> DateCheck(WhenFinder.find(text, now), zone, card.type == TYPE_IMAGE)
                }
            }
        }
    }

    fun parseWhen(s: String?, zone: ZoneId): Pair<Long, Boolean>? {
        val t = s?.trim().orEmpty()
        if (t.isEmpty()) return null
        return try {
            if (t.length <= 10) LocalDate.parse(t).atStartOfDay(zone).toInstant().toEpochMilli() to true
            else LocalDateTime.parse(t.take(16)).atZone(zone).toInstant().toEpochMilli() to false
        } catch (e: Exception) {
            null
        }
    }

    private fun fmtDate(ms: Long) = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, AppLocale.activeLocale()).format(java.util.Date(ms))

    internal fun jpegBase64(path: String): String {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > Limits.IMAGE_MAX_PX * 2) sample *= 2
        val bmp0 = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw AiException(AppLocale.stringOrFallback(R.string.err_image_read, "Could not read image."))
        val rot = try {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }
        val scale = minOf(1f, Limits.IMAGE_MAX_PX.toFloat() / maxOf(bmp0.width, bmp0.height))
        val m = Matrix().apply { postScale(scale, scale); postRotate(rot) }
        val bmp = Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, m, true)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    internal fun loadRgb(path: String, maxSide: Int): Triple<ByteArray, Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth <= 0) throw AiException(AppLocale.stringOrFallback(R.string.err_image_read, "Could not read image."))
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp0 = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw AiException(AppLocale.stringOrFallback(R.string.err_image_read, "Could not read image."))
        val rot = try {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }
        var scale = minOf(1f, maxSide.toFloat() / maxOf(bmp0.width, bmp0.height))
        val px = bmp0.width * scale * bmp0.height * scale
        if (px > ImagePolicy.HARD_CAP_PIXELS) scale *= Math.sqrt(ImagePolicy.HARD_CAP_PIXELS / px.toDouble()).toFloat()
        val m = Matrix().apply { postScale(scale, scale); postRotate(rot) }
        val bmp = Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, m, true)
        return rgb(bmp)
    }

    internal fun rgb(bmp: Bitmap): Triple<ByteArray, Int, Int> {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val out = ByteArray(w * h * 3)
        for (i in px.indices) {
            val c = px[i]; val a = (c ushr 24) and 0xff
            fun ch(v: Int) = ((v * a + 255 * (255 - a)) / 255).toByte()
            out[i * 3] = ch((c shr 16) and 0xff); out[i * 3 + 1] = ch((c shr 8) and 0xff); out[i * 3 + 2] = ch(c and 0xff)
        }
        return Triple(out, w, h)
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).trim().takeIf { s -> s.isNotEmpty() } }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
