package com.trevornk.ramblr

/** Minimal per-recording silence auto-stop seam so [DictationRuntime] tests can stub native VAD. */
internal interface SilenceAutoStopHandle {
    fun onChunk(buf: ByteArray, len: Int)
    fun release()
    /** #474: capture is restarting after a pause; time spent paused is not silence. */
    fun onResume() {}
}

/** Detect speech using 32 ms windows with an RMS threshold of -40 dBFS. */
class SilenceAutoStopSession(
    private val thresholdMs: Long,
    private val onSilenceThresholdExceeded: () -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : SilenceAutoStopHandle {
    companion object {
        const val WINDOW_SIZE = 512
        private const val MIN_RMS = 0.01f
    }

    private var pending = FloatArray(0)

    /** Wall-clock time speech was last detected; seeded to "now" at construction so silence from
     *  the very start of a recording (nobody has spoken yet) still counts toward the threshold --
     *  see [SilenceAutoStopDecision]'s kdoc. */
    private var lastSpeechAtMs: Long = nowMs()

    /** Guards against firing [onSilenceThresholdExceeded] more than once per recording -- a second
     *  silence window after the stop signal has already fired must be a no-op. */
    @Volatile private var triggered = false

    @Volatile private var released = false

    /** Feeds one raw PCM16 chunk (as delivered by [RecordingEngine]'s `onChunk` tee) to the VAD in
     *  [WINDOW_SIZE]-sample slices, and fires [onSilenceThresholdExceeded] exactly once when
     *  trailing silence first exceeds [thresholdMs]. */
    override fun onChunk(buf: ByteArray, len: Int) {
        if (released || triggered) return
        val newSamples = PcmFileBuffer.bytesToFloatArray(buf, len)
        val samples = if (pending.isEmpty()) newSamples else pending + newSamples

        var offset = 0
        while (samples.size - offset >= WINDOW_SIZE) {
            var energy = 0f
            for (i in offset until offset + WINDOW_SIZE) energy += samples[i] * samples[i]
            if (energy >= WINDOW_SIZE * MIN_RMS * MIN_RMS) {
                lastSpeechAtMs = nowMs()
            }
            offset += WINDOW_SIZE

            if (SilenceAutoStopDecision.shouldTrigger(lastSpeechAtMs, nowMs(), thresholdMs)) {
                triggered = true
                onSilenceThresholdExceeded()
                return
            }
        }
        pending = if (offset < samples.size) samples.copyOfRange(offset, samples.size) else FloatArray(0)
    }

    /** A resume is an explicit user act, so it gets a fresh silence window like a start does. Call
     *  only while the reader thread is parked in a pause. */
    override fun onResume() {
        lastSpeechAtMs = nowMs()
        triggered = false
    }

    override fun release() {
        released = true
    }
}
