package com.trevornk.ramblr

import android.content.Context
import java.io.File

internal object TinyAsrNative {
    internal val nativeLoaded: Boolean = try {
        System.loadLibrary("tinyasr_jni")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    const val CHUNK = 4096
    external fun load(asr: ByteArray, vad: ByteArray, threads: Int): Long
    external fun freeModel(model: Long)
    external fun language(model: Long, index: Int): String?
    external fun start(model: Long, language: ByteArray, context: ByteArray, live: Boolean): Long
    external fun push(handle: Long, pcm: FloatArray, offset: Int, count: Int, live: Boolean): ByteArray?
    external fun finishFile(handle: Long)
    external fun next(handle: Long): ByteArray?
    external fun close(handle: Long, live: Boolean)
}

private fun String.cString() = (this + '\u0000').encodeToByteArray()

/** Each transcriber exclusively owns one model and serializes its use and release. */
internal class TinyAsrModel private constructor(private val ctx: Context, private var handle: Long) {
    val languages = buildList<String> {
        while (true) add(TinyAsrNative.language(handle, size) ?: break)
    }

    fun start(live: Boolean): Long {
        if (handle == 0L) return 0
        val prefs = ctx.getSharedPreferences("ramblr", Context.MODE_PRIVATE)
        val lang = resolveTinyAsrLanguage(DictationLanguage.languageOrNull(prefs), languages)
        val terms = VocabularyTerms.parse(prefs.getString("custom_vocabulary_terms", VocabularyTerms.DEFAULT_SERIALIZED))
        return TinyAsrNative.start(handle, lang.cString(), terms.joinToString("\n").cString(), live)
    }

    fun release() {
        if (handle != 0L) TinyAsrNative.freeModel(handle)
        handle = 0
    }

    companion object {
        fun load(ctx: Context, asr: File, vad: File, threads: Int): TinyAsrModel? {
            if (!asr.isFile || !vad.isFile || !TinyAsrNative.nativeLoaded) return null
            val handle = TinyAsrNative.load(asr.absolutePath.cString(), vad.absolutePath.cString(), threads)
            if (handle == 0L) return null
            return TinyAsrModel(ctx.applicationContext, handle)
        }

        fun asrFile(dir: File) = File(dir, dir.name.removePrefix("tinyasr-") + ".tzf")
    }
}
