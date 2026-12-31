package com.trevornk.ramblr

import android.content.Context
import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** License metadata drives the consent prompt for non-free model downloads. */
data class ModelLicense(
    /** SPDX identifier where one exists, otherwise the license's published name. */
    val name: String,
    /** Canonical URL for the license text, shown to the user before a non-free download. */
    val url: String,
    /** True only if free/libre per DFSG/FSF/OSI -- see this type's kdoc. */
    val isFree: Boolean,
)

/** CC-BY-4.0: free, attribution only. NVIDIA's NeMo ASR checkpoints. */
val CC_BY_4_0 = ModelLicense("CC-BY-4.0", "https://creativecommons.org/licenses/by/4.0/", isFree = true)

/** CC-BY-SA-4.0: free, attribution + share-alike. Banafo/Kroko streaming model. */
val CC_BY_SA_4_0 = ModelLicense("CC-BY-SA-4.0", "https://creativecommons.org/licenses/by-sa/4.0/", isFree = true)

/** Apache-2.0: free. Silero VAD, and the mumble-cleanup fine-tune + its Qwen2.5 base. */
val APACHE_2_0 = ModelLicense("Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0", isFree = true)

/**
 * LFM Open License v1.0 -- **not** a free/open-source license, despite being free of charge for
 * most users. Section 5 terminates the right to commercial use for any legal entity at or above
 * $10M annual revenue, which discriminates against a field of endeavor and therefore fails
 * DFSG §6 / OSD §6 (verified against Liquid AI's published license text, not inferred from the
 * model card's "open" branding).
 */
val LFM_OPEN_LICENSE_1_0 = ModelLicense("LFM Open License v1.0", "https://www.liquid.ai/lfm-license", isFree = false)

/**
 * NVIDIA Open Model License -- **not** a free/open-source license, despite permitting both
 * redistribution and commercial use. It is not DFSG/FSF/OSI-approved and carries use
 * restrictions a FLOSS license may not (e.g. a litigation-termination clause and
 * product-liability/safety conditions on use), and [ModelLicense]'s own kdoc reserves
 * `isFree = true` for DFSG/FSF/OSI-free licenses -- so this MUST be `isFree = false`, which is
 * also what correctly routes any model under it through the existing
 * [Model.requiresLicenseConsent] opt-in flow the F-Droid inclusion policy requires.
 */
val NVIDIA_OPEN_MODEL_LICENSE = ModelLicense(
    "NVIDIA Open Model License",
    "https://www.nvidia.com/en-us/agreements/enterprise-software/nvidia-open-model-license/",
    isFree = false,
)

data class PinnedFile(val path: String, val url: String, val sha256: String, val size: Long)

data class Model(
    val name: String,
    val archive: String,
    val sizeMb: Int,
    val quality: String,
    val recommended: Boolean = false,
    /** SHA-256 for a single archive. TinyASR stores each compressed file's pin in [files]. */
    val sha256: String? = null,
    /** Separate legacy preview installs only. TinyASR shares the transcription directory. */
    val isStreaming: Boolean = false,
    val isLocalCleanup: Boolean = false,
    val sourceUrl: String? = null,
    val fileName: String? = null,
    val streamingModelType: String = "zipformer",
    val localSystemPrompt: String? = null,
    val isVadModel: Boolean = false,
    val license: ModelLicense = CC_BY_4_0,
    /** Each gzip member is verified before extraction to its name without the .gz suffix. */
    val files: List<PinnedFile>? = null,
) {
    /** True for any catalog entry installed as one file with no extraction step (#37's local-
     *  cleanup GGUFs and #108's VAD ONNX model) -- as opposed to the tar.bz2 ASR archives, which
     *  use [ModelDownloader.extractAndInstall] instead. */
    val isSingleFile: Boolean get() = isLocalCleanup || isVadModel

    /**
     * True when downloading this model requires showing the user its license terms first and
     * getting an explicit opt-in.
     *
     * F-Droid's inclusion policy requires that an app not download additional binaries without
     * consent that is opt-in and clearly explains what the user is agreeing to. A model whose
     * license is more restrictive than the app's own GPLv3 is precisely that case: the user
     * cannot be assumed to have accepted terms they were never shown.
     */
    val requiresLicenseConsent: Boolean get() = !license.isFree
}

private const val TINYASR_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"
private val sileroPin = PinnedFile(
    "silero_vad.onnx.gz", "${TINYASR_URL}silero_vad.onnx.gz",
    "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", 1_936_861,
)

val MODEL_CATALOG = listOf(
    Model(
        name = "TinyASR EN/ES/IT/PT",
        archive = "tinyasr-en-es-it-pt",
        sizeMb = 35,
        quality = "English, Spanish, Italian, Portuguese",
        recommended = true,
        license = APACHE_2_0,
        files = listOf(
            PinnedFile(
                "en-es-it-pt.tzf.gz", "${TINYASR_URL}en-es-it-pt.tzf.gz",
                "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", 32_201_841,
            ),
            sileroPin,
        ),
    ),
    Model(
        name = "TinyASR EN/RU/UK",
        archive = "tinyasr-en-ru-uk",
        sizeMb = 36,
        quality = "English, Russian, Ukrainian",
        license = APACHE_2_0,
        files = listOf(
            PinnedFile(
                "en-ru-uk.tzf.gz", "${TINYASR_URL}en-ru-uk.tzf.gz",
                "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", 33_400_935,
            ),
            sileroPin,
        ),
    ),
)

// Preview and transcription share one install. Each language pack includes Silero.
val STREAMING_MODEL_CATALOG = MODEL_CATALOG
val STREAMING_MODEL = MODEL_CATALOG.first()
val LOCAL_CLEANUP_MODEL_CATALOG = emptyList<Model>()
val VAD_MODEL_CATALOG = emptyList<Model>()
val SILERO_VAD_MODEL = Model(
    name = "Silero VAD",
    archive = "silero-vad",
    sizeMb = 2,
    quality = "Silence detection for auto-stop",
    isVadModel = true,
    fileName = "silero_vad.onnx",
    license = ModelLicense("MIT", "https://github.com/snakers4/silero-vad/blob/master/LICENSE", isFree = true),
)

sealed class DownloadState {
    data class Downloading(val progress: Float) : DownloadState()
    object Extracting : DownloadState()
    object Done : DownloadState()
    /** [cause] carries the original exception so [ModelDownloadWorker] can tell transient
     *  network failures (worth a WorkManager retry, #86) from terminal ones. */
    data class Error(val message: String, val cause: Exception? = null) : DownloadState()
}

/** Thrown when there isn't enough free space to safely download and extract a
 *  model. Kept distinct from generic IOException so callers/UI can show a
 *  specific "not enough space" message instead of a generic network error. */
class NotEnoughSpaceException(requiredBytes: Long, availableBytes: Long) : IOException(
    "Not enough free space: need ~${requiredBytes / 1_000_000} MB, " +
        "have ~${availableBytes / 1_000_000} MB available"
)

/** Thrown when the downloaded archive's SHA-256 doesn't match the catalog's pinned hash. A
 *  distinct type (not a bare IOException) because it's a *terminal* failure: the bytes on disk
 *  are complete-but-wrong, so retrying the download can't help until upstream changes (#86). */
class ChecksumMismatchException(expected: String, actual: String) : IOException(
    "Checksum mismatch: expected $expected, got $actual"
)

/** Thrown when a downloaded-and-verified model cannot be moved into place. Terminal for
 *  [ModelDownloadWorker.shouldRetry]: the network is not at fault, and a blind WorkManager retry
 *  used to re-download the entire file from byte 0 only to fail the same way (#368). */
class ModelInstallException(message: String, cause: Throwable?) : IOException(message, cause)

/** Thrown when a download is aborted because the WorkManager job was cancelled (L10). A distinct
 *  type so [ModelDownloadWorker.shouldRetry] classifies it terminal -- a user-cancelled download
 *  must not be retried by WorkManager's backoff. */
class DownloadCancelledException : IOException("Download cancelled")

object ModelDownloader {
    private const val TAG = "ModelDownloader"

    /** Log without ever failing the download: plain-JVM unit tests have no android.util.Log. */
    private fun logI(msg: String) { try { Log.i(TAG, msg) } catch (_: RuntimeException) {} }
    private fun logW(msg: String, e: Throwable) { try { Log.w(TAG, msg, e) } catch (_: RuntimeException) {} }

    internal val client = OkHttpClient.Builder()
        // Race routes so a blackholed IPv6 address cannot delay IPv4 (#363).
        .fastFallback(true)
        .readTimeout(60, TimeUnit.SECONDS).build()

    private val companionClient = client.newBuilder().followSslRedirects(false).build()
    private const val COMPANION_WORK_DIR = ".model-downloads"

    /** Multiplier applied to a model's compressed archive size to estimate the
     *  free space needed to safely download and extract it. We don't track
     *  exact uncompressed sizes per model, so this is a heuristic: 1x covers
     *  the compressed archive sitting in cache, and the remaining headroom
     *  covers the extracted files coexisting with it in staging before the
     *  atomic move to finalDir. These are bzip2-compressed ONNX weights,
     *  which don't expand dramatically, so 3x compressed size is comfortable
     *  headroom without being wasteful. */
    const val SPACE_HEADROOM_MULTIPLIER = 3L

    /** Headroom for single-file (GGUF) installs, in percent (#88): they are renamed in place,
     *  never extracted, so demanding 3x was a false NotEnoughSpaceException on phones that
     *  genuinely had room -- the 1117 MB Qwen 1.5B demanded ~3.35 GB free. 120% covers the file
     *  itself plus filesystem slack. */
    const val SINGLE_FILE_HEADROOM_PERCENT = 120L

    /**
     * Bytes still required to safely finish downloading and installing a model whose compressed
     * size is [sizeMb] megabytes. [singleFile] selects the rename-in-place headroom over the
     * extraction headroom, and [alreadyDownloadedBytes] credits a resumable partial file on disk
     * (previously a 90%-downloaded model still demanded the full multiple, #88).
     *
     * [sizeMb] is in decimal megabytes, matching the catalog and the multiplier below.
     */
    fun requiredSpaceBytes(sizeMb: Int, singleFile: Boolean = false, alreadyDownloadedBytes: Long = 0L): Long {
        val base = sizeMb.toLong() * 1_000_000L
        val withHeadroom = if (singleFile) base * SINGLE_FILE_HEADROOM_PERCENT / 100L
        else base * SPACE_HEADROOM_MULTIPLIER
        return (withHeadroom - alreadyDownloadedBytes).coerceAtLeast(0L)
    }

    /** True if [availableBytes] covers what [requiredSpaceBytes] says is still needed. */
    fun hasEnoughSpace(
        availableBytes: Long,
        sizeMb: Int,
        singleFile: Boolean = false,
        alreadyDownloadedBytes: Long = 0L,
    ): Boolean = availableBytes >= requiredSpaceBytes(sizeMb, singleFile, alreadyDownloadedBytes)

    /** "models" for a batch/offline model, "streaming_models" for a streaming one (#29),
     *  "cleanup_models" for the on-device cleanup GGUF model (#37), or "vad_models" for the
     *  Silero VAD model (#108) — kept out of files/models/ entirely so it's structurally
     *  impossible for [LocalTranscriber.availableModels]'s directory scan to ever see it. */
    private fun kindDir(model: Model) = when {
        model.isLocalCleanup -> "cleanup_models"
        model.isVadModel -> "vad_models"
        model.isStreaming -> "streaming_models"
        else -> "models"
    }

    /** The installed GGUF file for a local-cleanup [model], or null if it isn't fully installed.
     *  Only meaningful for [Model.isLocalCleanup] models. */
    fun localCleanupModelFile(ctx: Context, model: Model): File? {
        val dir = modelDir(ctx, model)
        if (!isInstalledDir(dir)) return null
        return File(dir, model.fileName ?: model.archive)
    }

    /** All packs include the same Silero weights. Ignore partial installs. */
    fun vadModelFile(ctx: Context, model: Model): File? {
        if (!model.isVadModel) return null
        return MODEL_CATALOG.firstNotNullOfOrNull { pack ->
            val dir = modelDir(ctx, pack)
            File(dir, model.fileName ?: model.archive).takeIf { isInstalledDir(dir) && it.isFile }
        }
    }

    /** Pure path computation, exposed separately from [modelDir] so it's testable without a real
     *  Android [Context]. */
    fun modelDirPath(filesDir: File, model: Model): File =
        File(filesDir, "${kindDir(model)}/${model.archive}")

    fun modelDir(ctx: Context, model: Model) = modelDirPath(ctx.filesDir, model)

    /** Staging dir for an in-progress extraction. Lives outside files/models/ (and the streaming
     *  equivalent) so a half-extracted model never shows up as installed. */
    private fun stagingDir(ctx: Context, model: Model) =
        File(ctx.cacheDir, "model-extract/${kindDir(model)}/${model.archive}")

    private fun companionWorkDir(filesDir: File, model: Model) =
        File(filesDir, "$COMPANION_WORK_DIR/${kindDir(model)}/${model.archive}")

    private fun previousInstall(staging: File) = staging.resolveSibling("previous")

    fun hasCompanionStage(ctx: Context, model: Model): Boolean =
        model.files != null && Files.exists(companionWorkDir(ctx.filesDir, model).toPath(), NOFOLLOW_LINKS)

    /** Completion marker in the published directory. */
    fun completeMarker(dir: File): File = File(dir, ".complete")

    /** True only if [dir] is a fully-installed model: present *and* marked complete.
     *  A directory left behind by an interrupted extraction has no marker and
     *  reads as not-installed, so it's never auto-selected and the download
     *  button reappears for it. */
    fun isInstalledDir(dir: File): Boolean = dir.isDirectory && completeMarker(dir).isFile

    fun isInstalled(ctx: Context, model: Model) = isInstalledDir(modelDir(ctx, model))

    /** A cleanup model without a source URL can only be installed manually. */
    fun isSideloadOnly(model: Model): Boolean = model.isLocalCleanup && model.sourceUrl == null

    /**
     * True when a checksum mismatch should trigger one automatic clean restart rather than failing
     * terminally: only when the failed attempt *resumed* a partial file ([resumedBytes] > 0), whose
     * on-disk bytes can be a mix of an old and a changed-upstream asset -- the checksum correctly
     * rejects that, but the self-heal is a fresh from-scratch download, not a manual re-tap (M16). A
     * from-scratch download that still mismatches is a genuine upstream/catalog mismatch and stays
     * terminal.
     */
    fun shouldCleanRetryAfterChecksumMismatch(resumedBytes: Long): Boolean = resumedBytes > 0

    /**
     * Download and extract model, blocking the calling thread until done (or
     * failed). Callbacks fire synchronously on the calling thread. Callers
     * (currently [ModelDownloadWorker]) run this under the per-model lifetime lock,
     * off the main thread.
     */
    internal fun download(
        ctx: Context,
        model: Model,
        isCancelled: () -> Boolean = { false },
        publish: (() -> Unit) -> Unit = { it() },
        pinnedClient: OkHttpClient = companionClient,
        onState: (DownloadState) -> Unit,
    ) {
        if (model.files == null && model.sourceUrl == null) {
            onState(DownloadState.Error("No download URL for ${model.name}"))
            return
        }
        val url = model.sourceUrl.orEmpty()
        val tmpFile = File(ctx.cacheDir, model.fileName ?: "${model.archive}.tar.bz2")
        val availableBytes = if (model.files != null) ctx.filesDir.usableSpace
        else minOf(ctx.cacheDir.usableSpace, ctx.filesDir.usableSpace)
        val staging = if (model.files != null) File(companionWorkDir(ctx.filesDir, model), "members")
        else stagingDir(ctx, model)
        runDownload(model, url, tmpFile, staging, modelDir(ctx, model), availableBytes, isCancelled,
            publish, pinnedClient, onState)
    }

    /** Context-free body of [download], split out so the whole download -> verify -> install state
     *  machine is testable against a MockWebServer and temp directories (#368). */
    internal fun runDownload(
        model: Model,
        url: String,
        tmpFile: File,
        staging: File,
        finalDir: File,
        availableBytes: Long,
        isCancelled: () -> Boolean,
        publish: (() -> Unit) -> Unit = { it() },
        pinnedClient: OkHttpClient = companionClient,
        onState: (DownloadState) -> Unit,
    ) {

        // Only cleared once downloadFile() returns successfully, i.e. the
        // archive on disk is complete. If a network error interrupts the
        // download partway, tmpFile is left in place so the next call can
        // resume it via HTTP Range instead of restarting from byte 0.
        var discardTmp = false
        try {
            if (isCancelled()) throw DownloadCancelledException()
            model.files?.let { files ->
                installPinnedFiles(model, files, staging, finalDir, availableBytes, isCancelled, publish,
                    pinnedClient, onState)
                onState(DownloadState.Done)
                return
            }
            val resumedBytes = if (tmpFile.isFile) tmpFile.length() else 0L
            if (!hasEnoughSpace(availableBytes, model.sizeMb, model.isSingleFile, resumedBytes)) {
                throw NotEnoughSpaceException(
                    requiredSpaceBytes(model.sizeMb, model.isSingleFile, resumedBytes),
                    availableBytes,
                )
            }
            // Set when the 416 probe already hashed the file against the pinned checksum, so the
            // verify step below does not hash hundreds of MB a second time.
            var verifiedByProbe = false
            val pinned = model.sha256
            downloadFile(url, tmpFile, isCancelled, onState, isCompleteLocally = { f ->
                (pinned != null && runCatching { verifyChecksum(f, pinned) }.isSuccess)
                    .also { if (it) verifiedByProbe = true }
            })
            logI("download complete for ${model.archive} (${tmpFile.length()} bytes)")
            // From here the file on disk is complete. Whether it is kept for the next attempt
            // depends on how this attempt ends (see the finally block).
            discardTmp = true
            // IllegalStateException, not IOException: a missing pinned hash is a catalog bug,
            // terminal for retry-classification purposes (#86), not a network condition.
            val expected = model.sha256
                ?: throw IllegalStateException("No checksum configured for ${model.archive}; refusing to install unverified")
            // Hashing 200-400 MB takes seconds on a phone; without a phase change the UI sits at
            // "Downloading: 100%" and a failure here looks like the download restarting (#368).
            onState(DownloadState.Extracting)
            try {
                if (!verifiedByProbe) verifyChecksum(tmpFile, expected)
                logI("checksum ok for ${model.archive}")
            } catch (e: ChecksumMismatchException) {
                // A resumed partial can carry a mix of old and changed-upstream bytes; rather than
                // fail terminally and force a manual re-tap, delete the stale partial and retry once
                // cleanly from byte 0 (M16). A from-scratch download that still mismatches is a real
                // upstream/catalog mismatch and propagates as terminal.
                if (!shouldCleanRetryAfterChecksumMismatch(resumedBytes)) throw e
                tmpFile.delete()
                discardTmp = false
                downloadFile(url, tmpFile, isCancelled, onState)
                discardTmp = true
                onState(DownloadState.Extracting)
                verifyChecksum(tmpFile, expected)
                logI("checksum ok for ${model.archive} (after clean restart)")
            }
            // The bytes are verified good from here on. If installing fails (disk full, odd
            // filesystem) keep the file: the next attempt then resumes at 100%, re-verifies and
            // retries only the install instead of re-downloading hundreds of MB (#368).
            discardTmp = false
            if (isCancelled()) throw DownloadCancelledException()
            try {
                if (model.isSingleFile) {
                    installSingleFile(tmpFile, finalDir, model.fileName ?: model.archive)
                } else {
                    extractAndInstall(tmpFile, staging, finalDir, model.archive, isCancelled)
                }
            } catch (e: DownloadCancelledException) {
                throw e
            } catch (e: Exception) {
                throw ModelInstallException("Downloaded ${model.name} but could not install it: ${e.message}", e)
            }
            discardTmp = true
            logI("install ok for ${model.archive}")
            onState(DownloadState.Done)
        } catch (e: Exception) {
            // Class + message only; messages never carry URLs with query strings.
            logW("download failed for ${model.archive} (${e.javaClass.simpleName}: ${e.message})", e)
            onState(DownloadState.Error(e.message ?: "Unknown error", e))
        } finally {
            // Checksum mismatch: fully present but wrong, so resuming cannot help -- delete it so
            // the next attempt starts clean. Success: the file has been moved/consumed.
            if (discardTmp) tmpFile.delete()
        }
    }

    private val safeComponent = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
    private val sha256Pin = Regex("[0-9a-f]{64}")

    private fun installPinnedFiles(
        model: Model,
        pins: List<PinnedFile>,
        staging: File,
        finalDir: File,
        availableBytes: Long,
        isCancelled: () -> Boolean,
        publish: (() -> Unit) -> Unit,
        pinnedClient: OkHttpClient,
        onState: (DownloadState) -> Unit,
    ) {
        check(pins.isNotEmpty() && !model.isSingleFile && model.sha256 == null &&
            model.sourceUrl == null && model.fileName == null) { "Invalid companion source for ${model.archive}" }
        check(safeComponent.matches(model.archive) && !model.archive.endsWith('.')) { "Invalid archive name" }
        val names = mutableSetOf<String>()
        val gzip = pins.first().path.endsWith(".gz")
        var total = 0L
        for (pin in pins) {
            val url = pin.url.toHttpUrlOrNull()
            val output = pin.path.removeSuffix(".gz")
            check(pin.path.endsWith(".gz") == gzip && safeComponent.matches(output) && !output.endsWith('.')) {
                "Invalid companion output for ${model.archive}"
            }
            check(safeComponent.matches(pin.path) && !pin.path.endsWith('.') &&
                names.add(pin.path.lowercase()) && sha256Pin.matches(pin.sha256) && pin.size > 0 &&
                url != null && url.isHttps && url.pathSegments.last() == pin.path && url.username.isEmpty() &&
                url.password.isEmpty() && url.query == null && url.fragment == null
            ) { "Invalid companion pin for ${model.archive}" }
            total = Math.addExact(total, pin.size)
        }

        if (isCancelled()) throw DownloadCancelledException()
        if (isInstalledDir(finalDir)) {
            cleanCompanionWorkDir(staging)
            return
        }
        recoverPrevious(staging, finalDir)
        // A killed process can leave a partly expanded pack or a pre-rename marker behind.
        val expanded = staging.resolveSibling("expanded")
        if (gzip) deleteTree(expanded.toPath())

        // Workspace on the install filesystem, outside the model directories scanned at runtime.
        val stage = staging.toPath()
        Files.createDirectories(stage)
        check(Files.isDirectory(stage, NOFOLLOW_LINKS)) { "Invalid model staging directory" }
        val marker = completeMarker(staging).toPath()
        val markerName = marker.fileName.toString()
        val expectedNames = pins.map { it.path }.toSet()
        val stagedNames = checkNotNull(staging.list()) { "Could not list model staging" }
        check(stagedNames.all { it == markerName || it in expectedNames }) { "Unexpected entries in model staging" }
        if (markerName in stagedNames) {
            val attributes = Files.readAttributes(marker, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            check(attributes.isRegularFile && attributes.size() == 0L) { "Invalid staged completion marker" }
            // An interrupted publish can leave this marker behind. Reverify the members below.
            Files.delete(marker)
        }
        val members = pins.map { it to File(staging, it.path) }
        var cachedBytes = 0L
        for ((pin, member) in members) {
            val path = member.toPath()
            if (!Files.exists(path, NOFOLLOW_LINKS)) continue
            check(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "Invalid staged companion: ${pin.path}" }
            // A bad or oversized file frees its existing space when discarded before refetch.
            cachedBytes += minOf(member.length(), pin.size)
        }
        val remaining = total - cachedBytes
        // Reserve space for the expanded pack while retaining compressed members for retries.
        val required = if (gzip) Math.addExact(remaining, Math.multiplyExact(total, 2L))
            else Math.addExact(remaining, maxOf(4096L, remaining / 5))
        if (availableBytes < required) throw NotEnoughSpaceException(required, availableBytes)

        var verifiedBytes = 0L
        for ((pin, member) in members) {
            if (isCancelled()) throw DownloadCancelledException()
            fetchPinnedFile(pin, member, isCancelled, pinnedClient) { downloaded ->
                onState(DownloadState.Downloading((verifiedBytes + downloaded).toFloat() / total))
            }
            verifiedBytes += pin.size
        }
        onState(DownloadState.Extracting)
        if (isCancelled()) throw DownloadCancelledException()
        try {
            check(staging.list()?.toSet() == expectedNames && members.all { (pin, member) ->
                Files.isRegularFile(member.toPath(), NOFOLLOW_LINKS) && member.length() == pin.size
            }) { "Incomplete staged companion set" }
            if (gzip) {
                Files.createDirectory(expanded.toPath())
                try {
                    for ((pin, member) in members) {
                        val output = File(expanded, pin.path.removeSuffix(".gz"))
                        inflateMember(member, output, isCancelled)
                    }
                    publishPinnedFiles(staging, finalDir, isCancelled, publish, ready = expanded)
                } finally {
                    deleteTree(expanded.toPath())
                }
            } else {
                publishPinnedFiles(staging, finalDir, isCancelled, publish)
            }
        } catch (e: DownloadCancelledException) {
            throw e
        } catch (e: Exception) {
            throw ModelInstallException("Downloaded ${model.name} but could not install it: ${e.message}", e)
        }
    }

    private fun inflateMember(member: File, output: File, isCancelled: () -> Boolean) {
        member.inputStream().buffered().use { compressed ->
            GZIPInputStream(compressed).use { input ->
                Files.newOutputStream(output.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW).use { sink ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) throw DownloadCancelledException()
                        val count = input.read(buffer)
                        if (count == -1) break
                        sink.write(buffer, 0, count)
                    }
                }
            }
        }
        check(output.length() > 0) { "Empty model file: ${output.name}" }
    }

    private fun fetchPinnedFile(
        pin: PinnedFile, member: File, isCancelled: () -> Boolean, pinnedClient: OkHttpClient,
        progress: (Long) -> Unit,
    ) {
        if (member.isFile && member.length() == pin.size) {
            try {
                verifyChecksum(member, pin.sha256, isCancelled)
                logI("verified cached companion ${pin.path} (${pin.size} bytes)")
                progress(pin.size)
                return
            } catch (_: ChecksumMismatchException) {
                Files.delete(member.toPath())
            }
        } else if (member.length() > pin.size) {
            Files.delete(member.toPath())
        }

        var resumedBytes = 0L
        fun fetchAndVerify() {
            if (isCancelled()) throw DownloadCancelledException()
            downloadFile(
                pin.url, member, isCancelled, {}, pinnedSize = pin.size, httpClient = pinnedClient,
                onPinnedBytes = { offset, bytes ->
                    resumedBytes = offset
                    progress(bytes)
                },
            )
            verifyChecksum(member, pin.sha256, isCancelled)
            logI("verified companion ${pin.path} (${pin.size} bytes, resumed at $resumedBytes)")
        }

        try {
            try {
                fetchAndVerify()
            } catch (e: ChecksumMismatchException) {
                if (!shouldCleanRetryAfterChecksumMismatch(resumedBytes)) throw e
                Files.delete(member.toPath())
                logI("retrying companion ${pin.path} from byte 0 after resumed verification failure")
                fetchAndVerify()
            }
        } catch (e: ChecksumMismatchException) {
            Files.deleteIfExists(member.toPath())
            throw e
        }
    }

    /**
     * Only an incomplete install is ever moved aside. A crash between the two renames leaves the
     * old directory at a fixed private path. Restore it before retrying, or discard it when the
     * completed replacement is already visible.
     */
    private fun recoverPrevious(staging: File, finalDir: File) {
        val workspace = staging.parentFile!!.toPath()
        if (!Files.exists(workspace, NOFOLLOW_LINKS)) return
        check(Files.isDirectory(workspace, NOFOLLOW_LINKS)) { "Invalid model workspace" }
        val previous = previousInstall(staging).toPath()
        if (!Files.exists(previous, NOFOLLOW_LINKS) || isInstalledDir(finalDir)) return
        check(Files.isDirectory(previous, NOFOLLOW_LINKS)) { "Invalid previous install" }
        val target = finalDir.toPath()
        check(!Files.exists(target, NOFOLLOW_LINKS)) { "Install path is occupied during recovery" }
        Files.createDirectories(target.parent)
        Files.move(previous, target, ATOMIC_MOVE)
    }

    private fun publishPinnedFiles(
        staging: File, finalDir: File, isCancelled: () -> Boolean, publish: (() -> Unit) -> Unit,
        ready: File = staging,
    ) {
        val target = finalDir.toPath()
        val previous = previousInstall(staging).toPath()
        val marker = completeMarker(ready).toPath()
        if (isInstalledDir(finalDir)) {
            cleanCompanionWorkDir(staging)
            return
        }
        Files.createDirectories(target.parent)
        var movedPrevious = false
        try {
            Files.createFile(marker)
            if (isCancelled()) throw DownloadCancelledException()
            if (Files.exists(target, NOFOLLOW_LINKS)) {
                check(Files.isDirectory(target, NOFOLLOW_LINKS)) { "Install path is not a directory" }
                Files.move(target, previous, ATOMIC_MOVE)
                movedPrevious = true
            }
            publish {
                if (isCancelled()) throw DownloadCancelledException()
                Files.move(ready.toPath(), target, ATOMIC_MOVE)
            }
        } catch (e: Exception) {
            runCatching { Files.deleteIfExists(marker) }.exceptionOrNull()?.let(e::addSuppressed)
            if (movedPrevious) {
                runCatching { recoverPrevious(staging, finalDir) }.exceptionOrNull()?.let(e::addSuppressed)
            }
            throw e
        }
        cleanCompanionWorkDir(staging)
    }

    // Files.walk does not follow symlinks, including a bad staging entry or workspace.
    private fun deleteTree(path: Path) {
        if (!Files.exists(path, NOFOLLOW_LINKS)) return
        Files.walk(path).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }

    private fun cleanCompanionWorkDir(staging: File) {
        try {
            val workspace = staging.parentFile!!.toPath()
            if (!Files.isDirectory(workspace, NOFOLLOW_LINKS)) {
                deleteTree(workspace)
                return
            }
            deleteTree(previousInstall(staging).toPath())
            deleteTree(staging.toPath())
            workspace.toFile().delete() // Remove the workspace if empty.
        } catch (e: Exception) {
            logW("could not clean up the companion workspace", e)
        }
    }

    /** Called after durable cancellation, under the model's lifetime lock. */
    internal fun delete(ctx: Context, model: Model) {
        val installed = modelDir(ctx, model)
        deleteTree(companionWorkDir(ctx.filesDir, model).toPath())
        deleteTree(stagingDir(ctx, model).toPath())
        if (Files.isDirectory(installed.toPath(), NOFOLLOW_LINKS) && isInstalledDir(installed)) {
            Files.deleteIfExists(completeMarker(installed).toPath())
        }
        deleteTree(installed.toPath())
    }

    /**
     * Pure helper: given the archive-directory names actually present on disk under one
     * `kindDir()` (e.g. "cleanup_models") and the archive names the current app version's catalog
     * still recognizes for that kind, returns which installed archive names are orphaned -- present
     * on disk but no longer in any catalog, e.g. because a model was removed after being found
     * incompatible (like the Q4_K_M mumble-cleanup build blowing the then-15s deadline on Trevor's
     * device). Split out from the [Context]-based [pruneOrphanedModelDirs] so the actual pruning
     * decision is unit-testable without touching real files.
     */
    fun orphanedArchives(installedArchiveDirNames: List<String>, catalogArchiveNames: Set<String>): List<String> =
        installedArchiveDirNames.filter { it !in catalogArchiveNames }

    /**
     * Deletes any installed model directory under "models", "streaming_models", or
     * "cleanup_models" whose archive name no longer appears in [MODEL_CATALOG],
     * [STREAMING_MODEL_CATALOG], or [LOCAL_CLEANUP_MODEL_CATALOG] respectively -- leftovers from a
     * model that was removed from the catalog after an app update (e.g. found incompatible on some
     * devices), which would otherwise sit on disk forever taking up space with no UI path to
     * discover or remove them. Pure [File]-based core (testable without a real [Context], same
     * split as [modelDirPath] vs [modelDir]). Also prunes companion workspaces for removed models
     * and recovers interrupted swaps for idle models still in the catalogs.
     */
    fun pruneOrphanedModelDirs(filesDir: File) {
        val catalogsByKindDir = mapOf(
            "models" to MODEL_CATALOG.map { it.archive }.toSet(),
            "streaming_models" to STREAMING_MODEL_CATALOG.map { it.archive }.toSet(),
            "cleanup_models" to LOCAL_CLEANUP_MODEL_CATALOG.map { it.archive }.toSet(),
            "vad_models" to VAD_MODEL_CATALOG.map { it.archive }.toSet(),
        )
        for ((kindDirName, catalogArchives) in catalogsByKindDir) {
            val kindDir = File(filesDir, kindDirName)
            val installedDirNames = kindDir.listFiles { f -> f.isDirectory }?.map { it.name }.orEmpty()
            for (orphan in orphanedArchives(installedDirNames, catalogArchives)) {
                try {
                    deleteTree(File(kindDir, orphan).toPath())
                } catch (e: Exception) {
                    logW("Failed to prune orphaned model dir $kindDirName/$orphan", e)
                }
            }
            val workspaces = File(filesDir, "$COMPANION_WORK_DIR/$kindDirName").listFiles().orEmpty()
            for (workspace in workspaces) {
                val archive = workspace.name
                val access = ModelDownloadAccess.forArchive(archive)
                access.tryExclusive {
                    if (access.removing) return@tryExclusive
                    try {
                        if (archive !in catalogArchives) {
                            deleteTree(workspace.toPath())
                        } else {
                            val staging = File(workspace, "members")
                            val installed = File(kindDir, archive)
                            if (isInstalledDir(installed)) cleanCompanionWorkDir(staging)
                            else recoverPrevious(staging, installed)
                        }
                    } catch (e: Exception) {
                        logW("Failed to recover model workspace $kindDirName/$archive", e)
                    }
                }
            }
        }
    }

    /** Safe to call unconditionally on every app/service start: an up-to-date install with
     *  nothing orphaned is a no-op scan. See [pruneOrphanedModelDirs] (File overload) for the
     *  actual logic. */
    fun pruneOrphanedModelDirs(ctx: Context) = pruneOrphanedModelDirs(ctx.filesDir)

    /**
     * What the "model_name" preference (the offline-model selection, #51) should become after
     * [deletedArchive] is uninstalled, given [currentArchive] ("" if nothing was selected) and
     * [remainingInstalled] (archives from [MODEL_CATALOG] still installed after the delete). Left
     * untouched if the deleted model wasn't the selected one. Otherwise falls back to another
     * installed model when one exists, or "" ("no model selected") so a stale reference to
     * now-deleted files is never left behind.
     */
    fun resolveSelectionAfterDelete(
        currentArchive: String,
        deletedArchive: String,
        remainingInstalled: List<String>,
    ): String {
        if (currentArchive != deletedArchive) return currentArchive
        return remainingInstalled.firstOrNull() ?: ""
    }

    /**
     * Resolves the "active" entry of a multi-tier catalog ([STREAMING_MODEL_CATALOG] or
     * [LOCAL_CLEANUP_MODEL_CATALOG], #50) given the archive persisted in that catalog's
     * "*_model_name" preference: the entry whose archive matches, or the catalog's `recommended`
     * entry if nothing matches (preference never set, or names an archive no longer in the
     * catalog) -- mirroring the offline model selection's existing fallback-to-installed/first
     * behavior in MainActivity, just pure and testable here.
     */
    fun resolveActiveModel(catalog: List<Model>, selectedArchive: String): Model =
        catalog.firstOrNull { it.archive == selectedArchive }
            ?: catalog.firstOrNull { it.recommended }
            ?: catalog.first()

    /**
     * Installed-aware [resolveActiveModel] (#134): the resolution every local-cleanup caller
     * (service, ProcessTextActivity, and CleanupActivity's picker/subtitle) must share, so the UI
     * and the running service can never disagree about which model is active.
     *
     * An explicit selection wins whenever the archive is still in the catalog, even if not
     * installed -- the pre-existing semantic above, which keeps a deliberate pick (with its
     * download pending) from silently changing. With NO explicit selection the recommended entry
     * is only preferred when it is actually installed; otherwise ANY installed catalog entry wins
     * before falling back to the recommended one (nothing installed -- a fresh install, where
     * recommended is what onboarding will download).
     *
     * This exists because flipping which entry is `recommended` (#134's LFM2.5 -> mumble-cleanup
     * default change) would otherwise strand existing users: a device with LFM2.5 installed and
     * the "local_cleanup_model_name" preference never written used to resolve to LFM via two
     * *different* code paths (LocalCleanupProvider's constant fallback vs. the recommended
     * fallback above). After the flip those paths diverge, and any path landing on the
     * not-installed recommended entry makes [localCleanupModelFile] return null -- silently
     * disabling local cleanup on a device where it worked yesterday. Installed-ness is a lambda
     * so the selection stays pure and unit-testable without a [Context].
     */
    fun resolveActiveModel(catalog: List<Model>, selectedArchive: String, isInstalled: (Model) -> Boolean): Model {
        catalog.firstOrNull { it.archive == selectedArchive }?.let { return it }
        val recommended = catalog.firstOrNull { it.recommended } ?: catalog.first()
        if (isInstalled(recommended)) return recommended
        return catalog.firstOrNull(isInstalled) ?: recommended
    }

    /** SHA-256 of [file] as lowercase hex. */
    fun sha256(file: File): String = sha256(file) { false }

    private fun sha256(file: File, isCancelled: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { src ->
            val buf = ByteArray(16384)
            var n: Int
            while (src.read(buf).also { n = it } != -1) {
                if (isCancelled()) throw DownloadCancelledException()
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Throws [IOException] if [file]'s SHA-256 doesn't match [expectedSha256]. */
    fun verifyChecksum(file: File, expectedSha256: String) =
        verifyChecksum(file, expectedSha256) { false }

    private fun verifyChecksum(file: File, expectedSha256: String, isCancelled: () -> Boolean) {
        val actual = sha256(file, isCancelled)
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            throw ChecksumMismatchException(expectedSha256, actual)
        }
    }

    /**
     * Extracts [archive] into a fresh [staging] directory, then atomically moves
     * the resulting `<archiveName>` directory into [finalDir] and writes the
     * completion marker last. Any prior contents of [finalDir] (e.g. a corrupt
     * install from before this fix) are replaced only once the new extraction
     * is verified good. On any failure, [staging] is removed and [finalDir] is
     * left untouched (or absent) — never left in a partially-written state.
     */
    fun extractAndInstall(
        archive: File, staging: File, finalDir: File, archiveName: String,
        isCancelled: () -> Boolean = { false },
    ) {
        try {
            staging.deleteRecursively()
            staging.mkdirs()
            extractTarBz2(archive, staging)

            val extractedRoot = File(staging, archiveName)
            if (!extractedRoot.isDirectory) {
                throw IOException("Archive did not produce expected directory: $archiveName")
            }

            if (isCancelled()) throw DownloadCancelledException()
            finalDir.parentFile?.mkdirs()
            installOverPrevious(finalDir) {
                // renameTo is atomic when staging/ and files/models/ share a filesystem
                // (the normal case for app-private storage); fall back to copy+delete
                // for the rare cross-filesystem case.
                if (!extractedRoot.renameTo(finalDir)) {
                    extractedRoot.copyRecursively(finalDir, overwrite = true)
                    extractedRoot.deleteRecursively()
                }
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * Swap-preserving install (#88): moves any existing [finalDir] aside (marker removed first
     * so it can never read as installed), runs [placeNewInstall] to put the new content at
     * [finalDir], writes the completion marker, and only then discards the old install. If
     * placing the new install throws (disk full mid-copy, cross-filesystem fallback failure),
     * the previous good install is restored -- previously it had already been deleted, so a
     * failed upgrade destroyed a working model.
     */
    private fun installOverPrevious(finalDir: File, placeNewInstall: () -> Unit) {
        val previous = File(finalDir.parentFile, ".previous-${finalDir.name}")
        previous.deleteRecursively()
        val previousWasComplete = isInstalledDir(finalDir)
        if (finalDir.isDirectory) {
            completeMarker(finalDir).delete()
            if (!finalDir.renameTo(previous)) {
                // Can't move it aside (odd filesystem state) -- fall back to the old
                // delete-first behavior rather than failing the install outright.
                finalDir.deleteRecursively()
            }
        }
        try {
            placeNewInstall()
            if (!completeMarker(finalDir).createNewFile()) {
                throw IOException("Failed to write completion marker")
            }
            previous.deleteRecursively()
        } catch (e: Exception) {
            finalDir.deleteRecursively()
            if (previous.isDirectory && previous.renameTo(finalDir) && previousWasComplete) {
                // Reinstate the marker only for an install that was genuinely complete before --
                // restoring it for a corrupt leftover would upgrade garbage to "installed".
                completeMarker(finalDir).createNewFile()
            }
            throw e
        }
    }

    /**
     * Installs a single downloaded file (e.g. a `.gguf`) directly into [finalDir] under
     * [fileName], with no extraction step -- the local-cleanup-model counterpart to
     * [extractAndInstall] (#37). Same atomic-move-then-mark-complete shape: any prior contents of
     * [finalDir] are replaced only once the new file is in place, and the completion marker is
     * written last so a half-installed model never reads as installed.
     */
    fun installSingleFile(file: File, finalDir: File, fileName: String) {
        finalDir.parentFile?.mkdirs()
        installOverPrevious(finalDir) {
            finalDir.mkdirs()
            val dest = File(finalDir, fileName)
            // renameTo is atomic when cacheDir and filesDir share a filesystem (the normal case
            // for app-private storage); fall back to copy+delete for the rare cross-filesystem
            // case.
            if (!file.renameTo(dest)) {
                file.copyTo(dest, overwrite = true)
            }
        }
    }

    /** HTTP Range header value to resume a download whose partial file already
     *  has [existingLength] bytes on disk, or null if there's nothing to resume. */
    fun rangeHeaderFor(existingLength: Long): String? =
        if (existingLength > 0) "bytes=$existingLength-" else null

    /** Decides how to continue a download given what's already on disk
     *  ([existingLength]) and how the server responded to our Range request
     *  ([responseCode]). Only a 206 (Partial Content) confirms the server
     *  honored the range; any other code (e.g. 200) means it sent the whole
     *  file from scratch, so we must overwrite rather than append. */
    fun planResume(existingLength: Long, responseCode: Int): ResumePlan =
        if (existingLength > 0 && responseCode == 206) ResumePlan(offset = existingLength, append = true)
        else ResumePlan(offset = 0L, append = false)

    /** True when a resume attempt got 416 Range Not Satisfiable for a Range we actually sent:
     *  the partial file on disk is at/past the asset's full length (process death after the
     *  download completed but before checksum/install, or the asset changed upstream). Resuming
     *  that file can never succeed — every retry would 416 forever — so the partial must be
     *  deleted and the download restarted from byte 0 (#68). False when no Range was sent
     *  ([existingLength] == 0): a 416 with no Range is just a broken server response, and
     *  restarting on it would loop. */
    fun shouldRestartAfterRangeNotSatisfiable(existingLength: Long, responseCode: Int): Boolean =
        existingLength > 0 && responseCode == 416

    /** True when a 416 response's unsatisfied-range Content-Range header ("bytes", then star, slash, total) reports a total equal to what is
     *  already on disk -- i.e. the partial file is in fact the complete asset (#368). */
    fun isCompleteFromRangeNotSatisfiable(existingLength: Long, contentRange: String?): Boolean {
        val total = contentRange?.trim()?.takeIf { it.startsWith("bytes */") }
            ?.substringAfter("bytes */")?.toLongOrNull() ?: return false
        return existingLength > 0 && total == existingLength
    }

    data class ResumePlan(val offset: Long, val append: Boolean)

    /** Total size of the full download, combining [offset] (bytes already on
     *  disk when resuming) with what the response reports. Prefers the
     *  authoritative total from a `Content-Range: bytes start-end/total`
     *  header when present, falling back to offset + Content-Length. */
    fun computeTotalBytes(offset: Long, contentLength: Long, contentRange: String?): Long {
        contentRange?.substringAfterLast('/')?.toLongOrNull()?.let { return it }
        return if (contentLength >= 0) offset + contentLength else -1L
    }

    private val pinnedContentRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+|[*])")

    /**
     * [isCompleteLocally] is consulted only on a 416 for a Range we sent, when the response has no
     * usable unsatisfied-range Content-Range header. Real hosts (Hugging Face -> xet CDN) send NO
     * Content-Range on that 416 (verified with curl, #368), so the file itself has to prove it is
     * complete -- the caller passes a checksum probe.
     */
    private fun downloadFile(
        url: String, dest: File, isCancelled: () -> Boolean, onState: (DownloadState) -> Unit,
        isCompleteLocally: (File) -> Boolean = { false },
        pinnedSize: Long? = null,
        httpClient: OkHttpClient = client,
        onPinnedBytes: (offset: Long, downloaded: Long) -> Unit = { _, _ -> },
    ) {
        if (isCancelled()) throw DownloadCancelledException()
        val existingLength = if (dest.isFile) dest.length() else 0L
        val requestBuilder = Request.Builder().url(url)
        if (pinnedSize != null) requestBuilder.header("Accept-Encoding", "identity")
        rangeHeaderFor(existingLength)?.let { requestBuilder.header("Range", it) }

        // use{} guarantees the response is closed on every exit, including the HTTP-error and
        // empty-body throws below -- those paths leaked the connection before (#88), which
        // combined with the (since-fixed) 416 wedge to leak one connection per retry tap.
        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (isCancelled()) throw DownloadCancelledException()
            if (shouldRestartAfterRangeNotSatisfiable(existingLength, response.code)) {
                // The partial may simply be the whole file: a previous attempt downloaded every
                // byte and was then interrupted (worker stopped / process killed while hashing or
                // installing). Deleting it here made every such interruption restart at 0% --
                // forever if the interruption recurs at the same point (#368). A server MAY say so
                // via `Content-Range: bytes */<total>`, but the real hosts omit it, so otherwise
                // ask the caller whether the bytes on disk already match the pinned checksum.
                if (pinnedSize == null && isCompleteFromRangeNotSatisfiable(existingLength, response.header("Content-Range"))) {
                    logI("416 reports $existingLength bytes already complete; keeping file for verification")
                    onState(DownloadState.Downloading(1f))
                    return
                }
                if (isCompleteLocally(dest)) {
                    logI("416 without Content-Range; $existingLength bytes on disk match the pinned checksum")
                    onState(DownloadState.Downloading(1f))
                    return
                }
                // Without this, download()'s keep-partial-for-resume logic retains the stale file
                // forever and every future attempt fails with "HTTP 416" (#68).
                response.close()
                if (pinnedSize == null) dest.delete() else Files.delete(dest.toPath())
                downloadFile(url, dest, isCancelled, onState, isCompleteLocally, pinnedSize, httpClient, onPinnedBytes)
                // Recurses at most once: no partial -> no Range header.
                return
            }
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body

            val plan = planResume(existingLength, response.code)
            if (pinnedSize != null && response.code == 206) {
                val range = response.header("Content-Range")?.let(pinnedContentRange::matchEntire)
                val start = range?.groupValues?.get(1)?.toLongOrNull()
                val end = range?.groupValues?.get(2)?.toLongOrNull()
                val size = range?.groupValues?.get(3)
                if (start != plan.offset || end == null || end !in plan.offset until pinnedSize ||
                    (size != "*" && size?.toLongOrNull() != pinnedSize)
                ) {
                    if (!plan.append) throw IOException("Unexpected companion Content-Range")
                    response.close()
                    Files.delete(dest.toPath())
                    downloadFile(url, dest, isCancelled, onState, isCompleteLocally, pinnedSize, httpClient, onPinnedBytes)
                    return
                }
            }
            val total = pinnedSize ?: computeTotalBytes(plan.offset, body.contentLength(), response.header("Content-Range"))
            var downloaded = plan.offset
            if (pinnedSize != null) onPinnedBytes(plan.offset, downloaded)

            body.byteStream().use { src ->
                FileOutputStream(dest, plan.append).use { dst ->
                    val buf = ByteArray(16384)
                    while (true) {
                        if (pinnedSize != null && downloaded < pinnedSize && isCancelled()) {
                            throw DownloadCancelledException()
                        }
                        // Read at most one byte past the pin to detect an oversized body.
                        val readLimit = if (pinnedSize == null) buf.size
                        else minOf(buf.size.toLong(), pinnedSize - downloaded + 1).toInt()
                        val n = src.read(buf, 0, readLimit)
                        if (n == -1) break
                        // Abort promptly on cancellation (L10): the partial file is left on disk so a
                        // later re-download resumes it via Range instead of restarting from byte 0.
                        if (isCancelled()) throw DownloadCancelledException()
                        if (pinnedSize != null && n > pinnedSize - downloaded) {
                            throw ChecksumMismatchException("$pinnedSize bytes", "more than $pinnedSize bytes")
                        }
                        dst.write(buf, 0, n)
                        downloaded += n
                        if (pinnedSize != null) onPinnedBytes(plan.offset, downloaded)
                        else if (total > 0)
                            onState(DownloadState.Downloading(downloaded.toFloat() / total))
                    }
                }
            }
            // A stream that ends early without an error would otherwise reach the checksum step
            // as a "complete" file, fail verification and be thrown away. Fail as a plain
            // (retryable) IOException instead and keep the partial for Range resume.
            if (total > 0 && downloaded != total) {
                throw IOException("Download ended early: got $downloaded of $total bytes")
            }
        }
    }

    /** Extract tar.bz2 to outDir. Validates paths to prevent traversal. */
    fun extractTarBz2(archive: File, outDir: File) {
        outDir.mkdirs()
        // The outer FileInputStream is in its own use{} so it still closes if the BZip2
        // constructor throws on a corrupt file (#88) -- previously only `tar` was managed.
        FileInputStream(archive).use { fileIn ->
            TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(fileIn))).use { tar ->
                // Compare against the canonical path *with* a trailing separator: a bare
                // startsWith let an entry canonicalizing to a sibling directory whose name
                // merely starts with outDir's string pass (#88; defense-in-depth -- catalog
                // downloads are SHA-256-pinned before extraction).
                val outRoot = outDir.canonicalPath + File.separator
                generateSequence { tar.nextEntry }.forEach { entry ->
                    val dest = File(outDir, entry.name)
                    val destPath = dest.canonicalPath
                    require(destPath == outDir.canonicalPath || destPath.startsWith(outRoot)) {
                        "Path traversal: ${entry.name}"
                    }
                    if (entry.isDirectory) dest.mkdirs()
                    else {
                        dest.parentFile?.mkdirs()
                        FileOutputStream(dest).use { tar.copyTo(it) }
                    }
                }
            }
        }
    }
}
