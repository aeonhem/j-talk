package com.trevornk.ramblr

/** Legacy cleanup slot policy, independent of native inference. */
class LocalCleanupModelSlot(private val idleUnloadMs: Long = IDLE_UNLOAD_MS) {
    private var loadedPath: String? = null
    private var lastUsedAtMs: Long = 0L
    private var consecutiveFailures = 0

    /** True when serving [requestedPath] requires a (re)load: nothing is held, or a different
     *  model is held (the user switched models in Settings since the last dictation). */
    fun needsReload(requestedPath: String): Boolean = loadedPath != requestedPath

    fun recordLoaded(path: String, nowMs: Long) {
        loadedPath = path
        lastUsedAtMs = nowMs
    }

    fun recordUsed(nowMs: Long) {
        lastUsedAtMs = nowMs
    }

    fun recordReleased() {
        loadedPath = null
        lastUsedAtMs = 0L
        consecutiveFailures = 0
    }

    /** A completion ran to a normal end: the held model is demonstrably healthy. */
    fun recordSuccess(nowMs: Long) {
        recordUsed(nowMs)
        consecutiveFailures = 0
    }

    /**
     * A completion on the held model failed. Returns true when the model must be dropped and
     * reloaded, false when it can serve the next call.
     *
     * Most failures are not evidence against the loaded model: a deadline abort on a slow phone,
     * a user cancel, the 512-piece cap, a repeat loop. Dropping the model for each cost a 4+ s
     * reload (mumble-cleanup-2stage on a Pixel 10a) that was charged to the *next* chunk's time
     * budget, so one slow chunk made the following one time out as well (#325). Those keep the
     * model, provided the native conversation was rolled back ([nativeResetOk], see
     * [LlamaCppInference.reusableAfterFailure]). Two guards keep that from masking real damage:
     * a failed rollback drops it, and so does a run of [MAX_CONSECUTIVE_FAILURES] failures with
     * no success between -- a model that keeps failing after a clean reset is not healthy
     * regardless of what the individual errors said.
     */
    fun recordFailure(nativeResetOk: Boolean): Boolean {
        consecutiveFailures++
        return !nativeResetOk || consecutiveFailures >= MAX_CONSECUTIVE_FAILURES
    }

    /** True when a held model has sat unused for the full idle window and should be unloaded.
     *  Never true for an empty slot. */
    fun idleExpired(nowMs: Long): Boolean =
        loadedPath != null && nowMs - lastUsedAtMs >= idleUnloadMs

    companion object {
        /** Matches [CleanupWaterfallCursor]'s 5-minute idle expiry: after this long with no
         *  dictation, the ~1 GB mapped model is not worth keeping resident. */
        const val IDLE_UNLOAD_MS = 5 * 60 * 1000L

        /** Failures in a row (no successful completion between) after which the model is reloaded. */
        const val MAX_CONSECUTIVE_FAILURES = 3
    }
}

/** Old download jobs may still request a release. J-Talk never loads a cleanup model. */
object LocalCleanupModelHolder {
    fun releaseAsync() = Unit
}
