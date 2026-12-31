package com.trevornk.ramblr

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal class TinyAsrOfflineFileDecoder(dir: File, threads: Int) : AutoCloseable {
    private val recognizer = checkNotNull(LocalTranscriber.load(
        InstrumentationRegistry.getInstrumentation().targetContext,
        checkNotNull(dir.listFiles()?.singleOrNull { it.extension == "tzf" }),
        File(dir, "silero_vad.onnx"),
        threads,
    ))

    fun decode(samples: FloatArray, sampleRate: Int): FileDecodeResult {
        val start = SystemClock.elapsedRealtimeNanos()
        return runCatching {
            val text = recognizer.transcribe(samples, sampleRate)
            val elapsed = SystemClock.elapsedRealtimeNanos() - start
            FileDecodeResult(text, elapsed, elapsed)
        }.getOrElse { failure -> FileDecodeResult(errorStage = "decode", error = failure) }
    }

    override fun close() = recognizer.release()
}

internal data class FileDecodeResult(
    val text: String? = null,
    val decodeNs: Long? = null,
    val startToResultNs: Long? = null,
    val errorStage: String? = null,
    val error: Throwable? = null,
)
