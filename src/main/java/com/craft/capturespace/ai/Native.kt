package com.craft.capturespace.ai

import android.os.Build
import androidx.annotation.StringRes
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import java.io.File

/** JNI to liboe_llama.so (llama.cpp + libmtmd, pinned in third_party/ENGINES.md). */
object NativeLlama {
    private val unavailableRes: Int? = loadLib("oe_llama")
    val unavailable: String? get() = unavailableProblem()
    fun unavailableProblem(): String? = unavailableRes?.let { AppLocale.stringOrFallback(it, "Local AI engine unavailable.") }

    @JvmStatic external fun nativeVersion(): String
    @JvmStatic external fun nativeLastError(): String
    @JvmStatic external fun nativeLoad(model: String, mmproj: String, nCtx: Int, nThreads: Int): Long
    @JvmStatic external fun nativeCancel(handle: Long)
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeGenerate(
        handle: Long, prompt: ByteArray, rgb: ByteArray?, width: Int, height: Int, maxTokens: Int,
        temp: Float, topP: Float, topK: Int, presencePenalty: Float,
        grammar: ByteArray?,
    ): ByteArray
}

/** JNI to liboe_whisper.so (whisper.cpp, pinned in third_party/ENGINES.md). */
object NativeWhisper {
    private val unavailableRes: Int? = loadLib("oe_whisper")
    val unavailable: String? get() = unavailableProblem()
    fun unavailableProblem(): String? = unavailableRes?.let { AppLocale.stringOrFallback(it, "Local speech engine unavailable.") }

    @JvmStatic external fun nativeLastError(): String
    @JvmStatic external fun nativeSystemInfo(): String
    @JvmStatic external fun nativeLoad(model: String): Long
    @JvmStatic external fun nativeCancel(handle: Long)
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeTranscribe(handle: Long, pcm16k: FloatArray, language: String, nThreads: Int): ByteArray
}

/** The engines are built for 64-bit ARM with ARMv8.2 dot product and half-precision maths. */
internal object CpuCheck {
    @get:StringRes
    val problemRes: Int? by lazy {
        if (Build.SUPPORTED_64_BIT_ABIS.none { it == "arm64-v8a" }) return@lazy R.string.err_cpu_not_arm64
        val features = try {
            File("/proc/cpuinfo").readLines().filter { it.startsWith("Features") }
                .flatMap { it.substringAfter(':').trim().split(Regex("\\s+")) }.toSet()
        } catch (_: Exception) { emptySet() }
        when {
            features.isEmpty() -> null
            "asimddp" !in features -> R.string.err_cpu_no_dotprod
            "fphp" !in features || "asimdhp" !in features -> R.string.err_cpu_no_fp16
            else -> null
        }
    }
}

@StringRes
private fun loadLib(name: String): Int? {
    CpuCheck.problemRes?.let { return it }
    return try {
        System.loadLibrary(name); null
    } catch (e: UnsatisfiedLinkError) {
        R.string.err_engine_unavailable
    }
}
