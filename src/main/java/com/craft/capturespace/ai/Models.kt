package com.craft.capturespace.ai

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateMapOf
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * One on-device model file: display [name], localized [purposeRes], verified Hugging Face [url],
 * exact [bytes] and [sha256], and unique [localName] on disk so paired `mmproj` files never collide.
 */
data class ModelFile(
    val name: String,
    @StringRes val purposeRes: Int,
    val url: String,
    val bytes: Long,
    val sha256: String,
    val localName: String = name,
)

/** Hardware-matched bundle of speech + text + vision models. */
data class ModelProfile(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int,
    val minRamGb: Int,
    val analysis: ModelFile,
    val vision: ModelFile,
    val speech: ModelFile,
) {
    val files: List<ModelFile> get() = listOf(analysis, vision, speech)
    val totalBytes: Long get() = files.sumOf { it.bytes }
}

sealed class ModelState {
    data object Missing : ModelState()
    data class Downloading(val done: Long, val total: Long) : ModelState()
    data object Verifying : ModelState()
    data object Ready : ModelState()
    data class Failed(val message: String) : ModelState()
}

/**
 * Manages on-device AI model profiles (Light 0.8B, Balanced 2B, Flagship/Max 4B), resumable
 * downloads, exact byte-size + SHA-256 verification, RAM detection and unused-model cleanup.
 */
object Models {
    // -------- Profile 1: Light / Fast (6+ GB RAM — default, 100% compatible with existing files) --------
    /** Qwen3.5-0.8B (Apache 2.0), Q4_K_M quantisation by Unsloth. Paired with [VISION]. */
    val ANALYSIS = ModelFile(
        name = "Qwen3.5-0.8B-Q4_K_M.gguf",
        purposeRes = R.string.model_purpose_llm_0_8b,
        url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
        bytes = 532_517_120L,
        sha256 = "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517",
        localName = "Qwen3.5-0.8B-Q4_K_M.gguf",
    )
    /** Vision projector paired with Qwen3.5-0.8B (keeps exact filename `mmproj-F16.gguf` for existing installs). */
    val VISION = ModelFile(
        name = "mmproj-F16.gguf",
        purposeRes = R.string.model_purpose_vision_0_8b,
        url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/mmproj-F16.gguf",
        bytes = 204_987_232L,
        sha256 = "56e4c6cfe73b0c82e3e82bc518d7591997e61d81f723fc41a586f4fa69ea2453",
        localName = "mmproj-F16.gguf",
    )
    val SPEECH = ModelFile(
        name = "ggml-small-q5_1.bin",
        purposeRes = R.string.model_purpose_speech_small,
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q5_1.bin",
        bytes = 190_085_487L,
        sha256 = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        localName = "ggml-small-q5_1.bin",
    )

    // -------- Profile 2: Balanced (8+ GB RAM) --------
    val LLM_2B = ModelFile(
        name = "Qwen3.5-2B-Q4_K_M.gguf",
        purposeRes = R.string.model_purpose_llm_2b,
        url = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
        bytes = 1_280_835_840L,
        sha256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223",
        localName = "Qwen3.5-2B-Q4_K_M.gguf",
    )
    val VISION_2B = ModelFile(
        name = "mmproj-F16.gguf (Qwen3.5-2B)",
        purposeRes = R.string.model_purpose_vision_2b,
        url = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/mmproj-F16.gguf",
        bytes = 668_227_264L,
        sha256 = "7035e9cb8d7c6a9681d07eef9a364783e86ea4cd73faab2eabb4f43a101830c7",
        localName = "mmproj-Qwen3.5-2B-F16.gguf",
    )
    val SPEECH_TURBO = ModelFile(
        name = "ggml-large-v3-turbo-q5_0.bin",
        purposeRes = R.string.model_purpose_speech_turbo,
        url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin",
        bytes = 574_041_195L,
        sha256 = "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
        localName = "ggml-large-v3-turbo-q5_0.bin",
    )

    // -------- Profile 3: Flagship / Max (12+ GB RAM) --------
    val LLM_4B = ModelFile(
        name = "Qwen3.5-4B-Q4_K_M.gguf",
        purposeRes = R.string.model_purpose_llm_4b,
        url = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_K_M.gguf",
        bytes = 2_740_937_888L,
        sha256 = "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4",
        localName = "Qwen3.5-4B-Q4_K_M.gguf",
    )
    val VISION_4B = ModelFile(
        name = "mmproj-F16.gguf (Qwen3.5-4B)",
        purposeRes = R.string.model_purpose_vision_4b,
        url = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/mmproj-F16.gguf",
        bytes = 672_423_616L,
        sha256 = "cd88edcf8d031894960bb0c9c5b9b7e1fea6ebee02b9f7ce925a00d12891f864",
        localName = "mmproj-Qwen3.5-4B-F16.gguf",
    )

    val PROFILE_LIGHT = ModelProfile("light", R.string.profile_light_title, R.string.profile_light_desc, 6, ANALYSIS, VISION, SPEECH)
    val PROFILE_BALANCED = ModelProfile("balanced", R.string.profile_balanced_title, R.string.profile_balanced_desc, 8, LLM_2B, VISION_2B, SPEECH_TURBO)
    val PROFILE_MAX = ModelProfile("max", R.string.profile_max_title, R.string.profile_max_desc, 12, LLM_4B, VISION_4B, SPEECH_TURBO)

    val PROFILES = listOf(PROFILE_LIGHT, PROFILE_BALANCED, PROFILE_MAX)

    /** Default profile list kept for compatibility with earlier code/tests. */
    val ALL = PROFILE_LIGHT.files
    val TOTAL_BYTES = ALL.sumOf { it.bytes } // 927,589,839

    /** Every distinct model file across all three profiles. */
    val ALL_UNIQUE = listOf(ANALYSIS, VISION, SPEECH, LLM_2B, VISION_2B, LLM_4B, VISION_4B, SPEECH_TURBO)

    /** Files from the earlier model set. Removed only once a profile has proved itself on the phone. */
    val RETIRED = listOf(
        "LFM2-VL-450M-Q4_0.gguf" to 219_307_424L,
        "mmproj-LFM2-VL-450M-Q8_0.gguf" to 103_890_016L,
        "ggml-tiny-q5_1.bin" to 32_152_673L,
    )

    fun profileById(id: String): ModelProfile = PROFILES.firstOrNull { it.id == id } ?: PROFILE_LIGHT

    fun activeProfile(): ModelProfile =
        if (App.isReady()) profileById(App.instance.settings.modelProfile) else PROFILE_LIGHT

    fun setActiveProfile(ctx: Context, id: String) {
        val target = profileById(id)
        if (App.instance.settings.modelProfile == target.id) return
        App.instance.settings.modelProfile = target.id
        App.instance.scope.launch {
            LocalAi.close()
            if (profileReady(target)) Pipeline.resumePending(ctx.applicationContext)
        }
    }

    // -------- Device RAM detection --------

    fun deviceRamBytes(ctx: Context): Long = try {
        val am = ctx.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        info.totalMem
    } catch (_: Exception) {
        0L
    }

    fun deviceRamLabel(ctx: Context): String {
        val b = deviceRamBytes(ctx)
        if (b <= 0L) return "—"
        return String.format(AppLocale.activeLocale(), "%.1f GB", b / (1024.0 * 1024.0 * 1024.0))
    }

    /** Recommends the best matching profile for this phone's total RAM. */
    fun recommendedProfileId(ctx: Context): String {
        val ram = deviceRamBytes(ctx)
        return when {
            ram >= 10_800_000_000L -> PROFILE_MAX.id      // 12+ GB RAM phones
            ram >= 7_200_000_000L -> PROFILE_BALANCED.id  // 8+ GB RAM phones
            else -> PROFILE_LIGHT.id                      // 6 GB and smaller phones
        }
    }

    /** True when the phone has less than ~10 GB physical RAM (shows gentle warning on Max 4B profile). */
    fun isUnder10GbRam(ctx: Context): Boolean {
        val ram = deviceRamBytes(ctx)
        return ram in 1L until 9_600_000_000L
    }

    // -------- Storage & cleanup --------

    /** Every byte the model folder really holds (all profiles, retired set, unfinished `.part` files). */
    fun diskUsed(ctx: Context): Long = dir(ctx).listFiles()?.sumOf { it.length() } ?: 0L

    /** Old files still on the phone, by exact name and size. */
    fun retiredPresent(ctx: Context) = RETIRED.mapNotNull { (n, b) -> File(dir(ctx), n).takeIf { it.exists() && it.length() == b } }

    /** Deletes the old set (exact name and size only); returns what was deleted. */
    fun deleteRetired(ctx: Context): List<String> = retiredPresent(ctx).filter { it.delete() }.map { it.name }

    /** Downloaded or partial model files belonging to profiles OTHER than the currently active profile. */
    fun unusedDownloadedModels(ctx: Context): List<ModelFile> {
        val activeFiles = activeProfile().files.map { it.localName }.toSet()
        return ALL_UNIQUE.filter { m ->
            m.localName !in activeFiles &&
                jobs[m.localName]?.isActive != true &&
                (file(ctx, m).exists() || part(ctx, m).exists())
        }
    }

    fun unusedDiskBytes(ctx: Context): Long =
        unusedDownloadedModels(ctx).sumOf { m -> file(ctx, m).length() + part(ctx, m).length() }

    /** Deletes downloaded models not used by the active profile; returns display names removed. */
    fun deleteUnusedModels(ctx: Context): List<String> {
        val targets = unusedDownloadedModels(ctx)
        targets.forEach { delete(ctx, it) }
        return targets.map { it.name }
    }

    /**
     * Copies a file picked by the user into private storage, keeping it only if it matches one of
     * [ALL_UNIQUE] by exact byte size and SHA-256 checksum (automatically distinguishing 0.8B, 2B
     * and 4B `mmproj-F16.gguf` files by size and hash).
     */
    fun import(ctx: Context, uri: android.net.Uri, onDone: (String) -> Unit) {
        App.instance.scope.launch {
            val msg = try {
                val cr = ctx.contentResolver
                var name: String? = null
                var size = -1L
                cr.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (ni >= 0) name = c.getString(ni)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
                val candidate = (if (size > 0) ALL_UNIQUE.firstOrNull { it.bytes == size } else null)
                    ?: ALL_UNIQUE.firstOrNull { it.localName == name || it.name == name }
                when {
                    candidate == null && size > 0 ->
                        AppLocale.string(ctx, R.string.model_err_not_known, name ?: "file")
                    candidate != null && size >= 0 && size != candidate.bytes ->
                        AppLocale.string(ctx, R.string.model_err_wrong_size)
                    dir(ctx).usableSpace < (candidate?.bytes ?: 200_000_000L) + 50_000_000L ->
                        AppLocale.string(ctx, R.string.model_err_no_space)
                    else -> {
                        val tmp = File(dir(ctx), "import_${System.currentTimeMillis()}.tmp")
                        cr.openInputStream(uri)!!.use { i -> FileOutputStream(tmp).use { o -> i.copyTo(o, 1 shl 20) } }
                        val m = ALL_UNIQUE.firstOrNull { it.bytes == tmp.length() } ?: candidate
                        if (m == null) {
                            tmp.delete()
                            AppLocale.string(ctx, R.string.model_err_not_known, name ?: "file")
                        } else {
                            cancel(m)
                            state[m.localName] = ModelState.Verifying
                            when {
                                tmp.length() != m.bytes -> {
                                    tmp.delete()
                                    val err = AppLocale.string(ctx, R.string.model_err_wrong_size)
                                    state[m.localName] = ModelState.Failed(err)
                                    "${m.name}: $err"
                                }
                                sha256(tmp) != m.sha256 -> {
                                    tmp.delete()
                                    val err = AppLocale.string(ctx, R.string.model_err_sha_mismatch)
                                    state[m.localName] = ModelState.Failed(err)
                                    "${m.name}: $err"
                                }
                                else -> {
                                    val f = file(ctx, m)
                                    f.delete(); part(ctx, m).delete()
                                    if (!tmp.renameTo(f)) {
                                        tmp.delete()
                                        AppLocale.string(ctx, R.string.model_err_save)
                                    } else {
                                        setVerified(m, f.lastModified())
                                        state[m.localName] = ModelState.Ready
                                        onReady(ctx)
                                        AppLocale.string(ctx, R.string.model_imported_ok, m.name)
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                "${AppLocale.string(ctx, R.string.model_err_save)} (${e.message ?: e.javaClass.simpleName})"
            }
            withContext(Dispatchers.Main) { onDone(msg) }
        }
    }

    val state = mutableStateMapOf<String, ModelState>()
    private val jobs = HashMap<String, Job>()

    fun stateOf(m: ModelFile): ModelState = state[m.localName] ?: ModelState.Missing

    fun dir(ctx: Context) = File(ctx.filesDir, "models").apply { mkdirs() }
    fun file(ctx: Context, m: ModelFile) = File(dir(ctx), m.localName)
    private fun part(ctx: Context, m: ModelFile) = File(dir(ctx), m.localName + ".part")

    /** Checks what is on the phone across all profiles (size, then SHA-256 once per file change). */
    fun refresh(ctx: Context) {
        App.instance.scope.launch { refreshNow(ctx) }
    }

    /** Same as [refresh], on the calling (background) thread. */
    fun refreshNow(ctx: Context) {
        for (m in ALL_UNIQUE) {
            if (jobs[m.localName]?.isActive == true) continue
            val f = file(ctx, m)
            state[m.localName] = when {
                !f.exists() -> ModelState.Missing
                f.length() != m.bytes -> ModelState.Failed(AppLocale.string(ctx, R.string.model_err_wrong_size))
                verifiedStamp(m) == f.lastModified() -> ModelState.Ready
                else -> {
                    state[m.localName] = ModelState.Verifying
                    if (sha256(f) == m.sha256) {
                        setVerified(m, f.lastModified())
                        ModelState.Ready
                    } else {
                        ModelState.Failed(AppLocale.string(ctx, R.string.model_err_sha_mismatch))
                    }
                }
            }
        }
    }

    fun profileReady(p: ModelProfile): Boolean = p.files.all { stateOf(it) == ModelState.Ready }

    /** True when all 3 models of the currently active profile are downloaded and verified. */
    fun allReady(): Boolean = profileReady(activeProfile())

    /** Once the active profile is verified, analyse any captures waiting for it. */
    private fun onReady(ctx: Context) {
        if (allReady()) App.instance.scope.launch { Pipeline.resumePending(ctx.applicationContext) }
    }

    fun download(ctx: Context, m: ModelFile) {
        if (jobs[m.localName]?.isActive == true || stateOf(m) == ModelState.Ready) return
        jobs[m.localName] = App.instance.scope.launch {
            state[m.localName] = try {
                fetch(ctx, m)
            } catch (e: Exception) {
                ModelState.Failed(
                    if (e is CancellationException) AppLocale.string(ctx, R.string.err_cancelled)
                    else AppLocale.string(ctx, R.string.model_err_download)
                )
            }
        }
        DownloadService.start(ctx.applicationContext)
    }

    fun downloadProfile(ctx: Context, p: ModelProfile) {
        p.files.forEach { download(ctx, it) }
    }

    fun cancel(m: ModelFile) { jobs[m.localName]?.cancel() }

    fun cancelAll() { ALL_UNIQUE.forEach { cancel(it) } }

    fun anyDownloading(): Boolean = ALL_UNIQUE.any { jobs[it.localName]?.isActive == true }

    /** Bytes downloaded and expected, over the downloads still running. */
    fun progress(): Pair<Long, Long> {
        var done = 0L; var total = 0L
        for (m in ALL_UNIQUE) {
            if (jobs[m.localName]?.isActive != true) continue
            total += m.bytes
            done += when (val s = stateOf(m)) {
                is ModelState.Downloading -> s.done
                ModelState.Verifying -> m.bytes
                else -> 0L
            }
        }
        return done to total
    }

    fun delete(ctx: Context, m: ModelFile) {
        cancel(m)
        if (activeProfile().files.any { it.localName == m.localName }) {
            App.instance.scope.launch { LocalAi.close() }
        }
        file(ctx, m).delete(); part(ctx, m).delete()
        App.instance.settings.prefs.edit().remove("model_ok_" + m.localName).apply()
        state[m.localName] = ModelState.Missing
    }

    private suspend fun fetch(ctx: Context, m: ModelFile): ModelState {
        if (App.instance.settings.modelsWifiOnly && !onUnmeteredNetwork(ctx)) {
            return ModelState.Failed(AppLocale.string(ctx, R.string.model_err_wifi_wait))
        }
        val part = part(ctx, m)
        if (part.length() > m.bytes) part.delete()
        val need = m.bytes - part.length()
        if (dir(ctx).usableSpace < need + 50_000_000L) {
            return ModelState.Failed(AppLocale.string(ctx, R.string.model_err_no_space))
        }
        if (need > 0) {
            val c = URL(m.url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 30_000
            if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")
            val code = c.responseCode
            val append = code == 206
            if (code != 200 && code != 206) {
                c.disconnect()
                return ModelState.Failed(AppLocale.string(ctx, R.string.model_err_http, code))
            }
            if (!append) part.delete()
            c.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = part.length()
                    var last = 0L
                    while (true) {
                        if (!currentCoroutineContext().isActive) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - last > 512 * 1024) {
                            state[m.localName] = ModelState.Downloading(done, m.bytes)
                            last = done
                        }
                    }
                }
            }
            c.disconnect()
        }
        state[m.localName] = ModelState.Verifying
        if (part.length() != m.bytes) return ModelState.Failed(AppLocale.string(ctx, R.string.model_err_incomplete))
        if (sha256(part) != m.sha256) {
            part.delete()
            return ModelState.Failed(AppLocale.string(ctx, R.string.model_err_damaged))
        }
        val f = file(ctx, m)
        if (!part.renameTo(f)) return ModelState.Failed(AppLocale.string(ctx, R.string.model_err_save))
        setVerified(m, f.lastModified())
        state[m.localName] = ModelState.Ready
        onReady(ctx)
        return ModelState.Ready
    }

    private fun onUnmeteredNetwork(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun verifiedStamp(m: ModelFile) = App.instance.settings.prefs.getLong("model_ok_" + m.localName, -1L)
    private fun setVerified(m: ModelFile, stamp: Long) = App.instance.settings.prefs.edit().putLong("model_ok_" + m.localName, stamp).apply()

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { r ->
            val buf = ByteArray(1 shl 20)
            while (true) { val n = r.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
