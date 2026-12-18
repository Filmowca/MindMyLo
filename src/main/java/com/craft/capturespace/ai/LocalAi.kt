package com.craft.capturespace.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import java.io.File

/** A failure the person can read; [offline] means "try again later". */
class AiException(val userMessage: String, val offline: Boolean = false, cause: Throwable? = null, val code: Int = 0) :
    Exception(userMessage, cause)

/** Vector maths for meaning-based matching, done on this phone. */
object Similarity {
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0.0 || nb == 0.0) 0f else (dot / (Math.sqrt(na) * Math.sqrt(nb))).toFloat()
    }

    fun centroid(vecs: List<FloatArray>): FloatArray? {
        if (vecs.isEmpty()) return null
        val n = vecs[0].size
        val out = FloatArray(n)
        vecs.filter { it.size == n }.forEach { v -> for (i in 0 until n) out[i] += v[i] }
        return normalize(out)
    }

    fun normalize(v: FloatArray): FloatArray {
        val len = Math.sqrt(v.sumOf { (it * it).toDouble() })
        return if (len == 0.0) v else FloatArray(v.size) { (v[it] / len).toFloat() }
    }
}

/** Sampling settings for one request (see ENGINES.md for where each comes from). */
data class Sampling(val temp: Float, val topP: Float, val topK: Int, val presencePenalty: Float) {
    companion object {
        /** Qwen3.5 model card, non-thinking mode, images. */
        val IMAGE_CARD = Sampling(0.7f, 0.8f, 20, 1.5f)
        /** Qwen3.5 model card, non-thinking mode, text. */
        val TEXT_CARD = Sampling(1.0f, 1.0f, 20, 2.0f)
        /** Structured notes (JSON, held to [NotesGrammar]). */
        val NOTES = Sampling(0.1f, 0.8f, 20, 0.0f)
    }
}

/**
 * The bounded picture policy. A picture is scaled so its longer side is at most [DEFAULT_SIDE]
 * (or [DETAIL_SIDE] for screenshots, which usually carry small text), never above [HARD_CAP_PIXELS].
 */
object ImagePolicy {
    const val DEFAULT_SIDE = 768
    const val DETAIL_SIDE = 1280
    const val HARD_CAP_PIXELS = 1280 * 1280
}

/**
 * On-device AI runtime: Qwen3.5 (0.8B / 2B / 4B with its paired vision projector) through llama.cpp,
 * and Whisper (small / large-v3-turbo) through whisper.cpp, running offline on this phone's CPU.
 * One request runs at a time; speech and text engines are never loaded together.
 */
object LocalAi {
    private const val TAG = "OE-ai"
    const val N_CTX = 4096
    const val MARKER = "<__media__>" // mtmd_default_marker()

    private val lock = Any()
    @Volatile private var llama = 0L
    @Volatile private var loadedProfileId = ""
    @Volatile private var whisper = 0L
    @Volatile private var loadedSpeechLocal = ""
    @Volatile private var busyHandle = 0L to ""

    /** Null when the engine can run here; otherwise the localized reason it can't. */
    val engineProblem: String? get() = NativeLlama.unavailableProblem() ?: NativeWhisper.unavailableProblem()

    /** Engine present on this phone and all three model files of the active profile verified. */
    val ready: Boolean get() = engineProblem == null && Models.allReady()

    /** Built-in self-test has passed on this phone for this app version and active profile. */
    val proven: Boolean
        get() {
            if (!App.isReady()) return false
            val p = Models.activeProfile()
            val prefs = App.instance.settings.prefs
            return prefs.getBoolean(provenKey(p.id), false) ||
                (p.id == Models.PROFILE_LIGHT.id && prefs.getBoolean(legacyProvenKey(), false))
        }

    private fun legacyProvenKey(): String {
        val ver = App.instance.packageManager.getPackageInfo(App.instance.packageName, 0).longVersionCodeCompat()
        return "engine_selftest_ok_$ver"
    }

    private fun provenKey(profileId: String): String = "${legacyProvenKey()}_$profileId"

    val statusLine: String
        get() {
            val p = Models.activeProfile()
            val pName = AppLocale.stringOrFallback(p.titleRes, p.id)
            return when {
                engineProblem != null -> engineProblem!!
                !Models.allReady() -> AppLocale.stringOrFallback(R.string.ai_status_need_models, "Download models for $pName.", pName)
                !proven -> AppLocale.stringOrFallback(R.string.ai_status_unproven, "Profile $pName ready.", pName)
                else -> AppLocale.stringOrFallback(R.string.ai_status_local_ready, "Running locally with $pName.", pName)
            }
        }

    fun busy(): Boolean = busyHandle.first != 0L

    private fun threads() = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    private fun ensureLlama(ctx: Context): Long {
        val p = Models.activeProfile()
        if (llama != 0L && loadedProfileId == p.id) return llama
        if (llama != 0L) { NativeLlama.nativeFree(llama); llama = 0L; loadedProfileId = "" }
        engineProblem?.let { throw AiException(it) }
        if (!Models.profileReady(p)) throw AiException(AppLocale.string(ctx, R.string.err_models_not_installed))
        if (whisper != 0L) { NativeWhisper.nativeFree(whisper); whisper = 0L; loadedSpeechLocal = "" }
        val t0 = SystemClock.elapsedRealtime()
        val h = try {
            NativeLlama.nativeLoad(Models.file(ctx, p.analysis).path, Models.file(ctx, p.vision).path, N_CTX, threads())
        } catch (e: OutOfMemoryError) { 0L }
        if (h == 0L) throw AiException(NativeLlama.nativeLastError().ifBlank { AppLocale.string(ctx, R.string.err_model_load) })
        Log.i(TAG, "profile=${p.id} text+vision engine loaded in ${SystemClock.elapsedRealtime() - t0} ms; ${memLine()}")
        llama = h
        loadedProfileId = p.id
        return h
    }

    private fun ensureWhisper(ctx: Context): Long {
        val p = Models.activeProfile()
        if (whisper != 0L && loadedSpeechLocal == p.speech.localName) return whisper
        if (whisper != 0L) { NativeWhisper.nativeFree(whisper); whisper = 0L; loadedSpeechLocal = "" }
        engineProblem?.let { throw AiException(it) }
        if (Models.stateOf(p.speech) != ModelState.Ready) throw AiException(AppLocale.string(ctx, R.string.err_speech_not_installed))
        if (llama != 0L) { NativeLlama.nativeFree(llama); llama = 0L; loadedProfileId = "" }
        val h = try { NativeWhisper.nativeLoad(Models.file(ctx, p.speech).path) } catch (e: OutOfMemoryError) { 0L }
        if (h == 0L) throw AiException(NativeWhisper.nativeLastError().ifBlank { AppLocale.string(ctx, R.string.err_speech_load) })
        Log.i(TAG, "speech=${p.speech.localName} engine loaded; ${memLine()}")
        whisper = h
        loadedSpeechLocal = p.speech.localName
        return whisper
    }

    /** Builds a Qwen3.5 chat prompt with thinking off, matching its chat template. */
    fun chatPrompt(system: String, user: String, withImage: Boolean): String = buildString {
        append("<|im_start|>system\n").append(system.trim()).append("<|im_end|>\n")
        append("<|im_start|>user\n")
        if (withImage) append(MARKER)
        append(user.trim()).append("<|im_end|>\n")
        append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
    }

    private fun generate(ctx: Context, prompt: String, rgb: ByteArray?, w: Int, h: Int, maxTokens: Int, s: Sampling, grammar: String? = null): String =
        synchronized(lock) {
            val handle = ensureLlama(ctx)
            busyHandle = handle to "llama"
            try {
                val t0 = SystemClock.elapsedRealtime()
                val out = NativeLlama.nativeGenerate(
                    handle, prompt.toByteArray(Charsets.UTF_8), rgb, w, h, maxTokens,
                    s.temp, s.topP, s.topK, s.presencePenalty,
                    grammar?.toByteArray(Charsets.UTF_8),
                )
                Log.i(TAG, "${if (rgb != null) "image" else "text"} task took ${SystemClock.elapsedRealtime() - t0} ms; ${memLine()}")
                String(out, Charsets.UTF_8).replace("<think>", "").replace("</think>", "").trim()
            } catch (e: RuntimeException) {
                throw AiException(e.message ?: AppLocale.string(ctx, R.string.err_model_load))
            } catch (e: OutOfMemoryError) {
                close()
                throw AiException(AppLocale.string(ctx, R.string.err_oom))
            } finally { busyHandle = 0L to "" }
        }

    /** Reads a picture (RGB bytes, [w] x [h]) with the prompt. */
    fun analyseImage(ctx: Context, system: String, prompt: String, rgb: ByteArray, w: Int, h: Int, maxTokens: Int = 768, s: Sampling = Sampling.NOTES, grammar: String? = null): String =
        generate(ctx, chatPrompt(system, prompt, true), rgb, w, h, maxTokens, s, grammar)

    /** Text in, text out. */
    fun summariseText(ctx: Context, system: String, prompt: String, maxTokens: Int = 768, s: Sampling = Sampling.NOTES, grammar: String? = null): String =
        generate(ctx, chatPrompt(system, prompt, false), null, 0, 0, maxTokens, s, grammar)

    data class Transcript(val language: String, val text: String)

    /** Speech to text via whisper.cpp; [language] is a Whisper code ("pl", "en", "de", "es", "fr", "uk") or "auto". */
    fun transcribeAudio(ctx: Context, path: String, language: String = AppLocale.resolveWhisperLanguage()): Transcript {
        val pcm = try { AudioDecode.to16kMono(path) } catch (e: AiException) { throw e } catch (e: Exception) {
            throw AiException(AppLocale.string(ctx, R.string.err_audio_decode, e.javaClass.simpleName))
        }
        if (pcm.isEmpty()) throw AiException(AppLocale.string(ctx, R.string.err_recording_empty))
        return synchronized(lock) {
            val handle = ensureWhisper(ctx)
            busyHandle = handle to "whisper"
            try {
                val t0 = SystemClock.elapsedRealtime()
                val raw = String(NativeWhisper.nativeTranscribe(handle, pcm, language, threads()), Charsets.UTF_8)
                Log.i(TAG, "speech task: ${pcm.size / AudioDecode.RATE} s audio in ${SystemClock.elapsedRealtime() - t0} ms; ${memLine()}")
                Transcript(raw.substringBefore('\n'), raw.substringAfter('\n', "").trim())
            } catch (e: RuntimeException) {
                throw AiException(e.message ?: AppLocale.string(ctx, R.string.err_speech_failed))
            } finally {
                busyHandle = 0L to ""
                NativeWhisper.nativeFree(handle); whisper = 0L; loadedSpeechLocal = ""
            }
        }
    }

    /**
     * Memory-safe chunked speech-to-text for long Meeting Mode recordings:
     * decodes 4-minute segments one by one and transcribes them sequentially with live progress callbacks,
     * freeing Whisper cleanly at the end so Qwen has full RAM for Map-Reduce meeting minutes.
     */
    fun transcribeAudioChunked(
        ctx: Context,
        path: String,
        durationMs: Long = 0L,
        language: String = AppLocale.resolveWhisperLanguage(),
        checkCancel: () -> Unit = {},
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Transcript {
        val parts = ArrayList<String>()
        var detectedLang = ""
        try {
            AudioDecode.decodeChunks16kMono(path, knownDurationMs = durationMs) { idx, approxTotal, startSec, chunkPcm ->
                checkCancel()
                onProgress(idx + 1, approxTotal)
                val piece = synchronized(lock) {
                    val handle = ensureWhisper(ctx)
                    busyHandle = handle to "whisper"
                    try {
                        val t0 = SystemClock.elapsedRealtime()
                        val raw = String(NativeWhisper.nativeTranscribe(handle, chunkPcm, language, threads()), Charsets.UTF_8)
                        Log.i(TAG, "meeting chunk ${idx + 1}/$approxTotal (${chunkPcm.size / AudioDecode.RATE}s) in ${SystemClock.elapsedRealtime() - t0} ms; ${memLine()}")
                        Transcript(raw.substringBefore('\n'), raw.substringAfter('\n', "").trim())
                    } catch (e: RuntimeException) {
                        throw AiException(e.message ?: AppLocale.string(ctx, R.string.err_speech_failed))
                    } finally {
                        busyHandle = 0L to ""
                    }
                }
                if (detectedLang.isBlank() && piece.language.isNotBlank()) detectedLang = piece.language
                if (piece.text.isNotBlank()) {
                    if (approxTotal > 1) {
                        val mm = startSec / 60
                        val ss = startSec % 60
                        parts += "[%02d:%02d] %s".format(mm, ss, piece.text)
                    } else {
                        parts += piece.text
                    }
                }
            }
        } catch (e: AiException) {
            throw e
        } catch (e: Exception) {
            throw AiException(AppLocale.string(ctx, R.string.err_audio_decode, e.javaClass.simpleName))
        } finally {
            synchronized(lock) {
                if (whisper != 0L) {
                    NativeWhisper.nativeFree(whisper)
                    whisper = 0L
                    loadedSpeechLocal = ""
                }
            }
        }
        return Transcript(detectedLang, parts.joinToString("\n\n").trim())
    }

    fun cancel() {
        val (h, kind) = busyHandle
        if (h == 0L) return
        if (kind == "llama") NativeLlama.nativeCancel(h) else NativeWhisper.nativeCancel(h)
    }

    /** Frees both engines (used when switching profiles, restoring backup, or trimming memory). */
    fun close() {
        cancel()
        synchronized(lock) {
            if (llama != 0L) { NativeLlama.nativeFree(llama); llama = 0L; loadedProfileId = "" }
            if (whisper != 0L) { NativeWhisper.nativeFree(whisper); whisper = 0L; loadedSpeechLocal = "" }
        }
    }

    /** Peak and current memory of this process, from /proc/self/status. */
    fun memLine(): String = try {
        val m = File("/proc/self/status").readLines().associate { it.substringBefore(':') to it.substringAfter(':').trim() }
        "peak RAM ${m["VmHWM"]}, now ${m["VmRSS"]}"
    } catch (_: Exception) { "memory unknown" }

    /** Runs a live text and vision check on the active profile and records timings + RAM. */
    fun selfTest(ctx: Context): String {
        val p = Models.activeProfile()
        val t0 = SystemClock.elapsedRealtime()
        val text = summariseText(ctx, "You answer briefly.", "Reply with just the number: what is 12 plus 30?", 16, Sampling(0.2f, 0.8f, 20, 0f))
        val t1 = SystemClock.elapsedRealtime()
        val bmp = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(Color.WHITE)
            drawText("PICK UP KEYS 4 PM", 40f, 180f, Paint().apply { color = Color.BLACK; textSize = 56f; isAntiAlias = true })
        }
        val (rgb, w, h) = Pipeline.rgb(bmp)
        val seen = analyseImage(ctx, "You read pictures.", "What text is written in this picture? Reply with the text only.", rgb, w, h, 32, Sampling(0.2f, 0.8f, 20, 0f))
        val t2 = SystemClock.elapsedRealtime()
        val okText = text.contains("42")
        val okImage = seen.uppercase().contains("KEYS")
        val unexpected = AppLocale.string(ctx, R.string.selftest_unexpected)
        val report = AppLocale.string(
            ctx,
            R.string.selftest_report_fmt,
            text.take(40),
            t1 - t0,
            if (okText) "OK" else unexpected,
            seen.take(60),
            t2 - t1,
            if (okImage) "OK" else unexpected,
            memLine(),
        )
        Log.i(TAG, "self-test (${p.id}): text=$okText image=$okImage ${t1 - t0}ms/${t2 - t1}ms ${memLine()}")
        if (okText && okImage) App.instance.settings.prefs.edit().putBoolean(provenKey(p.id), true).apply()
        val prefix = AppLocale.string(ctx, if (okText && okImage) R.string.selftest_passed else R.string.selftest_failed)
        return prefix + report
    }
}

@Suppress("DEPRECATION")
private fun android.content.pm.PackageInfo.longVersionCodeCompat(): Long =
    if (android.os.Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
