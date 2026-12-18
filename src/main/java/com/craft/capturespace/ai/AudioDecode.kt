package com.craft.capturespace.ai

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import java.nio.ByteOrder

/** Decodes any audio file Android can read into 16 kHz mono float PCM (what whisper.cpp takes). */
object AudioDecode {
    const val RATE = 16_000
    /** Hard cap for single-buffer decode so a single array can't exhaust memory: 30 min = ~115 MB. */
    const val MAX_SECONDS = 30 * 60
    /** Streaming chunk length for long Meeting Mode recordings: 4 minutes (~14.6 MB float PCM RAM peak). */
    const val CHUNK_SECONDS = 4 * 60
    /** Up to 4 hours of continuous meeting audio when decoded in streaming chunks. */
    const val MAX_MEETING_SECONDS = 4 * 3600

    fun to16kMono(path: String): FloatArray {
        val ex = MediaExtractor()
        ex.setDataSource(path)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?: run { ex.release(); throw AiException(AppLocale.stringOrFallback(R.string.err_no_audio_track, "No audio track found.")) }
        ex.selectTrack(track)
        val inFmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(inFmt, null, null, 0)
        codec.start()

        var srcRate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        val mono = FloatArrayBuilder()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        val maxSrcSamples = MAX_SECONDS.toLong() * 192_000
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        if (floatPcm) {
                            val fb = buf.asFloatBuffer()
                            while (fb.remaining() >= channels) { var s = 0f; repeat(channels) { s += fb.get() }; mono.add(s / channels) }
                        } else {
                            val sb = buf.asShortBuffer()
                            while (sb.remaining() >= channels) { var s = 0f; repeat(channels) { s += sb.get() / 32768f }; mono.add(s / channels) }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (mono.size > maxSrcSamples) outputDone = true
                    }
                }
            }
        } finally {
            codec.stop(); codec.release(); ex.release()
        }
        return resample(mono.toArray(), srcRate, RATE).let { if (it.size > MAX_SECONDS * RATE) it.copyOf(MAX_SECONDS * RATE) else it }
    }

    /**
     * Streams a long recording in bounded [chunkSeconds] windows (default 4 min, ~14.6 MB float PCM)
     * so 1–4 hour Meeting Mode recordings transcribe sequentially in whisper.cpp without exhausting RAM.
     */
    fun decodeChunks16kMono(
        path: String,
        knownDurationMs: Long = 0L,
        chunkSeconds: Int = CHUNK_SECONDS,
        onChunk: (chunkIndex: Int, approxTotalChunks: Int, startSec: Int, pcm16k: FloatArray) -> Unit,
    ) {
        val ex = MediaExtractor()
        ex.setDataSource(path)
        val track = (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run {
            ex.release()
            throw AiException(AppLocale.stringOrFallback(R.string.err_no_audio_track, "No audio track found."))
        }
        ex.selectTrack(track)
        val inFmt = ex.getTrackFormat(track)
        val fmtDurationMs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
        val estDurationSec = when {
            knownDurationMs > 1000L -> (knownDurationMs / 1000L).toInt()
            fmtDurationMs > 1000L -> (fmtDurationMs / 1000L).toInt()
            else -> ((java.io.File(path).length() / 8_000L).toInt()).coerceAtLeast(chunkSeconds)
        }.coerceAtMost(MAX_MEETING_SECONDS)
        val approxTotal = ((estDurationSec + chunkSeconds - 1) / chunkSeconds).coerceAtLeast(1)

        val codec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(inFmt, null, null, 0)
        codec.start()

        var srcRate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        val mono = FloatArrayBuilder()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var emittedChunks = 0
        var totalSecondsDecoded = 0

        fun flushChunk(minSamplesRequired: Int) {
            if (mono.size < minSamplesRequired) return
            val pcm16k = resample(mono.toArray(), srcRate, RATE)
            mono.clear()
            if (pcm16k.isNotEmpty()) {
                val totalEst = maxOf(approxTotal, emittedChunks + 1)
                onChunk(emittedChunks, totalEst, totalSecondsDecoded, pcm16k)
                totalSecondsDecoded += (pcm16k.size / RATE)
                emittedChunks++
            }
        }

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        if (floatPcm) {
                            val fb = buf.asFloatBuffer()
                            while (fb.remaining() >= channels) {
                                var s = 0f
                                repeat(channels) { s += fb.get() }
                                mono.add(s / channels)
                            }
                        } else {
                            val sb = buf.asShortBuffer()
                            while (sb.remaining() >= channels) {
                                var s = 0f
                                repeat(channels) { s += sb.get() / 32768f }
                                mono.add(s / channels)
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        val chunkTargetSamples = chunkSeconds * srcRate
                        if (mono.size >= chunkTargetSamples) {
                            flushChunk(chunkTargetSamples)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (totalSecondsDecoded >= MAX_MEETING_SECONDS) outputDone = true
                    }
                }
            }
            // Emit trailing audio chunk (> 0.5 s)
            flushChunk((srcRate / 2).coerceAtLeast(1))
        } finally {
            codec.stop()
            codec.release()
            ex.release()
        }
    }

    /** Linear-interpolation resampler with a simple box low-pass when shrinking. */
    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || x.isEmpty()) return x
        val src = if (from > to) {
            val k = (from / to).coerceAtLeast(1)
            if (k == 1) x else FloatArray(x.size) { i ->
                var s = 0f; var n = 0
                for (j in maxOf(0, i - k / 2) until minOf(x.size, i + (k + 1) / 2)) { s += x[j]; n++ }
                s / n
            }
        } else x
        val outLen = (src.size.toLong() * to / from).toInt()
        val ratio = from.toDouble() / to
        return FloatArray(outLen) { i ->
            val p = i * ratio
            val a = p.toInt().coerceAtMost(src.size - 1)
            val b = (a + 1).coerceAtMost(src.size - 1)
            val t = (p - a).toFloat()
            src[a] * (1 - t) + src[b] * t
        }
    }

    private class FloatArrayBuilder {
        private var data = FloatArray(1 shl 16)
        var size = 0; private set
        fun add(v: Float) { if (size == data.size) data = data.copyOf(data.size * 2); data[size++] = v }
        fun clear() { size = 0; if (data.size > (1 shl 20)) data = FloatArray(1 shl 16) }
        fun toArray(): FloatArray = data.copyOf(size)
    }
}
