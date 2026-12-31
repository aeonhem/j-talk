package com.trevornk.ramblr

import android.content.Context
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

class LocalTranscriber private constructor(private val model: TinyAsrModel) {
    internal enum class ModelFiles { MISSING, INCOMPLETE, READY }
    internal val isParakeetModel = false

    internal fun spokenLanguage(dictationLanguage: String?): String? =
        dictationLanguage?.takeIf { it in model.languages }

    fun transcribe(samples: FloatArray, sampleRate: Int = 16000): String {
        if (samples.isEmpty()) return ""
        require(sampleRate == 16000)
        return decode { push -> push(samples) }
    }

    fun transcribeFile(file: File): String = decode { push ->
        PcmFileBuffer.forEachChunk(file, SEGMENT_READ_CHUNK_SAMPLES, push)
    }

    // Never release the model while a file decoder borrows it.
    @Synchronized
    private fun decode(feed: ((FloatArray) -> Unit) -> Unit): String {
        val file = model.start(live = false)
        check(file != 0L) { "TinyASR could not start decoding" }
        try {
            val text = StringBuilder()
            fun drain() {
                while (true) {
                    val json = TinyAsrNative.next(file) ?: break
                    val piece = TinyAsrJsonParser.text(json.decodeToString())
                    if (piece.isBlank()) continue
                    if (text.isNotEmpty()) text.append(' ')
                    text.append(piece)
                }
            }
            feed { pcm ->
                for (offset in pcm.indices step TinyAsrNative.CHUNK) {
                    val count = minOf(TinyAsrNative.CHUNK, pcm.size - offset)
                    TinyAsrNative.push(file, pcm, offset, count, false)
                    drain()
                }
            }
            TinyAsrNative.finishFile(file)
            drain()
            return text.toString()
        } finally {
            TinyAsrNative.close(file, false)
        }
    }

    @Synchronized
    fun release() = model.release()

    // Retain the external segmenter for callers supplying their own VAD.
    fun transcribeSegmented(
        file: File,
        vad: VadHandle,
        sampleRate: Int = 16000,
        chunkSamples: Int = SEGMENT_READ_CHUNK_SAMPLES,
    ): String = transcribeSegmented(file, vad, sampleRate, chunkSamples, timing = null)

    internal fun transcribeSegmented(
        file: File,
        vad: VadHandle,
        sampleRate: Int,
        chunkSamples: Int,
        timing: PipelineMeasurement?,
        prerecordedLive: Boolean = false,
    ): String = decodeSegments(file, vad, sampleRate, chunkSamples, prerecordedLive, isParakeetModel) { segment ->
        timing.measureLocal(LocalTimingStage.DECODE) { transcribe(segment, sampleRate) }
    }

    companion object {
        private const val PRERECORDED_LIVE_PRE_ROLL_MS = 900
        private const val PARAKEET_MIN_RMS = 0.0001f
        private const val PARAKEET_TARGET_RMS = 0.04f
        private const val PARAKEET_MAX_GAIN = 8f
        private const val PARAKEET_PEAK_LIMIT = 0.9f

        /** ~1s of 16kHz audio per read in [transcribeSegmented] — small enough to keep the read
         *  side flat, large enough not to churn one allocation per 512-sample VAD window. */
        const val SEGMENT_READ_CHUNK_SAMPLES = 16000

        internal data class SegmentedDecodeOutcome(
            val text: String,
            val segmentCount: Int,
        )

        internal fun preRollSamplesFor(sampleRate: Int, prerecordedLive: Boolean): Int =
            if (prerecordedLive) {
                sampleRate * PRERECORDED_LIVE_PRE_ROLL_MS / 1000
            } else {
                SpeechSegmenter.PRE_ROLL_SAMPLES
            }

        internal fun decodeSegments(
            file: File,
            vad: VadHandle,
            sampleRate: Int,
            chunkSamples: Int,
            prerecordedLive: Boolean,
            isParakeet: Boolean,
            decode: (FloatArray) -> String,
        ): String = decodeSegmentsWithOutcome(
            file, vad, sampleRate, chunkSamples, prerecordedLive, isParakeet, decode,
        ).text

        internal fun decodeSegmentsWithOutcome(
            file: File,
            vad: VadHandle,
            sampleRate: Int,
            chunkSamples: Int,
            prerecordedLive: Boolean,
            isParakeet: Boolean,
            decode: (FloatArray) -> String,
        ): SegmentedDecodeOutcome {
            val results = mutableListOf<String>()
            val preRollSamples = preRollSamplesFor(sampleRate, prerecordedLive)
            val segmenter = SpeechSegmenter(vad, preRollSamples = preRollSamples)
            val onSegment: (FloatArray) -> Unit = { segment ->
                if (prerecordedLive && isParakeet) boostQuietParakeetInput(segment)
                results += decode(segment)
            }

            PcmFileBuffer.forEachChunk(file, chunkSamples) { chunk -> segmenter.accept(chunk, onSegment) }
            segmenter.finish(onSegment)

            return SegmentedDecodeOutcome(
                text = SegmentedTranscript.join(results),
                segmentCount = results.size,
            )
        }

        internal fun boostQuietParakeetInput(samples: FloatArray) {
            if (samples.isEmpty()) return
            var sumSquares = 0.0
            var peak = 0f
            for (sample in samples) {
                peak = maxOf(peak, abs(sample))
                sumSquares += sample.toDouble() * sample
            }
            val rms = sqrt(sumSquares / samples.size).toFloat()
            if (rms < PARAKEET_MIN_RMS || rms >= PARAKEET_TARGET_RMS || peak >= PARAKEET_PEAK_LIMIT) return

            // The emitted array belongs to this decode; VAD history stays at capture level.
            val gain = minOf(PARAKEET_MAX_GAIN, PARAKEET_TARGET_RMS / rms, PARAKEET_PEAK_LIMIT / peak)
            for (i in samples.indices) samples[i] *= gain
        }

        fun availableModels(ctx: Context): List<String> =
            MODEL_CATALOG.filter { modelFiles(ctx, it) == ModelFiles.READY }.map { it.archive }

        internal fun modelFiles(ctx: Context, model: Model): ModelFiles {
            val dir = ModelDownloader.modelDir(ctx, model)
            if (!ModelDownloader.isInstalledDir(dir)) return ModelFiles.MISSING
            return if (TinyAsrModel.asrFile(dir).isFile && File(dir, "silero_vad.onnx").isFile) {
                ModelFiles.READY
            } else ModelFiles.INCOMPLETE
        }

        fun create(ctx: Context, modelName: String): LocalTranscriber? {
            val model = MODEL_CATALOG.find { it.archive == modelName } ?: return null
            if (modelFiles(ctx, model) != ModelFiles.READY) return null
            val dir = ModelDownloader.modelDir(ctx, model)
            return load(ctx, TinyAsrModel.asrFile(dir), File(dir, "silero_vad.onnx"),
                LocalTranscriptionThreads.threadsOrDefault(ctx))
        }

        internal fun load(ctx: Context, asr: File, vad: File, threads: Int): LocalTranscriber? =
            TinyAsrModel.load(ctx, asr, vad, threads)?.let { LocalTranscriber(it) }
    }
}
