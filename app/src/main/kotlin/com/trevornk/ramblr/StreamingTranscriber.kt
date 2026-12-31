package com.trevornk.ramblr

import android.content.Context
import java.io.File

/** Preview only. Final text always comes from the recorded audio pipeline. */
class StreamingTranscriber private constructor(private val model: TinyAsrModel) {
    private var session = 0L
    private val committed = StringBuilder()
    private var partial = ""

    @Synchronized
    fun beginSession() {
        endSession()
        session = model.start(live = true)
    }

    @Synchronized
    fun acceptChunk(samples: FloatArray, sampleRate: Int): String? {
        if (session == 0L || sampleRate != 16000) return null
        for (offset in samples.indices step TinyAsrNative.CHUNK) {
            val count = minOf(TinyAsrNative.CHUNK, samples.size - offset)
            val events = TinyAsrNative.push(session, samples, offset, count, true) ?: continue
            for (event in TinyAsrJsonParser.events(events.decodeToString())) {
                if (event.type == "partial") {
                    partial = event.text
                } else {
                    if (event.type == "replace") committed.clear()
                    if (committed.isNotEmpty()) committed.append(' ')
                    committed.append(event.text)
                    partial = ""
                }
            }
        }
        return "$committed $partial".trim()
    }

    @Synchronized
    fun endSession() {
        // Do not run a final full-context pass on the UI thread for discarded previews.
        if (session != 0L) TinyAsrNative.close(session, true)
        session = 0
        committed.clear()
        partial = ""
    }

    @Synchronized
    fun release() {
        endSession()
        model.release()
    }

    companion object {
        fun isAvailable(ctx: Context, model: Model): Boolean =
            LocalTranscriber.modelFiles(ctx, model) == LocalTranscriber.ModelFiles.READY

        fun create(ctx: Context, model: Model): StreamingTranscriber? {
            if (!isAvailable(ctx, model)) return null
            val dir = ModelDownloader.modelDir(ctx, model)
            return TinyAsrModel.load(ctx, TinyAsrModel.asrFile(dir), File(dir, "silero_vad.onnx"), 2)
                ?.let { StreamingTranscriber(it) }
        }
    }
}
