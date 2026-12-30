package com.hamzah.blaze.engine

import android.content.Context
import android.media.MediaScannerConnection
import android.util.Log
import org.json.JSONObject
import com.hamzah.blaze.data.DownloadRecord
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.util.FileNaming
import com.hamzah.blaze.util.Platform
import com.hamzah.blaze.util.Storage
import com.hamzah.blaze.util.ThumbnailStore
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

data class DownloadResult(
    val folder: File,
    val mainFile: File,
    val captionsFile: File?,
    val warning: String?
)

object YtDlpEngine {
    private const val TAG = "BlazeEngine"
    private const val PREFS = "blaze_engine"
    private const val BUNDLED_HASH = "bundled_engine_hash"
    private const val ASSET_YTDLP = "yt-dlp"
    private const val ASSET_VERSION = "yt-dlp.version"
    private const val LAST_UPDATE_CHECK = "last_update_check"
    private const val LAST_UPDATE_OK = "last_update_ok"
    private const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val UPDATE_RETRY_MS = 6L * 60L * 60L * 1000L
    private const val PROBE_TIMEOUT_MS = 60_000L
    private const val NATIVE_PROBE_TIMEOUT_MS = 3_200L

    private val lock = Mutex()
    private val activeOperations = AtomicInteger(0)
    private val updateRunning = MutableStateFlow(false)
    private data class CachedProbe(val infoJson: String, val at: Long, val probe: MediaProbe)
    private val probeCache = java.util.concurrent.ConcurrentHashMap<String, CachedProbe>()
    private val probeScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.IO
    )
    private val inFlightProbes =
        java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<MediaProbe>>()
    @Volatile
    private var bundledChecked = false
    private const val PROBE_CACHE_MS = 10L * 60L * 1000L

    @Volatile
    private var initialized = false

    @Volatile
    private var aria2cReady = false

    @Volatile
    var version: String? = null
        private set

    suspend fun ensureReady(context: Context, forceReinstall: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock {
            val appContext = context.applicationContext
            if (!initialized) {
                Log.d(TAG, "Initializing bundled Python runtime")
                FFmpeg.getInstance().init(appContext)
                runCatching {
                    Aria2c.getInstance().init(appContext)
                    aria2cReady = true
                }
                YoutubeDL.getInstance().init(appContext)
                initialized = true
            }
            installBundledEngine(appContext, forceReinstall)
        }
    }

    private fun installBundledEngine(context: Context, force: Boolean) {
        try {
            val assetHash = context.assets.open(ASSET_YTDLP).use { sha256(it) }
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!force && bundledChecked && version != null) return
            val assetVersion = context.assets.open(ASSET_VERSION).bufferedReader().use { it.readText().trim() }
            if (!force && prefs.getString(BUNDLED_HASH, null) == assetHash) {
                bundledChecked = true
                version = currentVersion(context) ?: assetVersion
                return
            }

            version = assetVersion
            Log.d(TAG, "Installing bundled yt-dlp $version")
            val target = File(
                context.noBackupFilesDir,
                "youtubedl-android/yt-dlp/yt-dlp"
            )
            target.parentFile?.mkdirs()
            context.assets.open(ASSET_YTDLP).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            prefs.edit().putString(BUNDLED_HASH, assetHash).apply()
            bundledChecked = true
        } catch (error: Throwable) {
            Log.e(TAG, "Could not install bundled engine", error)
            version = currentVersion(context)
        }
    }

    private fun sha256(input: java.io.InputStream): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    suspend fun autoUpdateIfDue(context: Context) = withContext(Dispatchers.IO) {
        if (!updateRunning.compareAndSet(false, true)) return@withContext
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastChecked = prefs.getLong(LAST_UPDATE_CHECK, 0L)
            val lastSucceeded = prefs.getBoolean(LAST_UPDATE_OK, false)
            val interval = if (lastSucceeded) UPDATE_INTERVAL_MS else UPDATE_RETRY_MS
            if (System.currentTimeMillis() - lastChecked < interval) return@withContext
            if (activeOperations.get() > 0 || Downloads.activeCount() > 0) return@withContext

            ensureReady(context)
            val status = YoutubeDL.getInstance().updateYoutubeDL(
                context.applicationContext,
                YoutubeDL.UpdateChannel.STABLE
            )
            version = currentVersion(context) ?: version
            prefs.edit()
                .putLong(LAST_UPDATE_CHECK, System.currentTimeMillis())
                .putBoolean(LAST_UPDATE_OK, true)
                .apply()
            Log.d(TAG, "Automatic yt-dlp update finished: $status (${version ?: "unknown"})")
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(TAG, "Automatic yt-dlp update failed; keeping the current engine", error)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(LAST_UPDATE_CHECK, System.currentTimeMillis())
                .putBoolean(LAST_UPDATE_OK, false)
                .apply()
        } finally {
            updateRunning.value = false
        }
    }

    private suspend fun startOperation() {
        while (true) {
            while (updateRunning.value) updateRunning.first { !it }
            activeOperations.incrementAndGet()
            if (!updateRunning.value) return
            activeOperations.decrementAndGet()
        }
    }

    suspend fun probe(
        context: Context,
        url: String,
        platform: Platform? = null
    ): MediaProbe {
        val cached = probeCache[url]
        if (cached != null && System.currentTimeMillis() - cached.at <= PROBE_CACHE_MS) {
            return cached.probe
        }
        inFlightProbes[url]?.let { return it.await() }
        val appContext = context.applicationContext
        val created = probeScope.async {
            activeOperations.incrementAndGet()
            try {
                probeInternal(appContext, url, platform)
            } finally {
                activeOperations.decrementAndGet()
            }
        }
        val existing = inFlightProbes.putIfAbsent(url, created)
        if (existing != null) {
            created.cancel()
            return existing.await()
        }
        created.invokeOnCompletion { inFlightProbes.remove(url, created) }
        return created.await()
    }

    private suspend fun probeInternal(
        context: Context,
        url: String,
        platform: Platform?
    ): MediaProbe {
        val resolvedPlatform = platform ?: if (YouTubeEngine.isYouTubeUrl(url)) {
            Platform.YOUTUBE
        } else {
            null
        }
        if (resolvedPlatform != Platform.INSTAGRAM && resolvedPlatform != Platform.YOUTUBE) {
            probeScope.launch { runCatching { ensureReady(context) } }
        }
        if (resolvedPlatform == Platform.YOUTUBE) {
            try {
                val native = kotlinx.coroutines.withTimeoutOrNull(NATIVE_PROBE_TIMEOUT_MS) {
                    YouTubeEngine.probe(url)
                }
                if (native != null) {
                    probeCache[url] = CachedProbe(native.infoJson, System.currentTimeMillis(), native.probe)
                    return native.probe
                }
                Log.w(TAG, "Fast YouTube probe returned nothing; falling back to yt-dlp")
            } catch (canceled: kotlinx.coroutines.CancellationException) {
                throw canceled
            } catch (unavailable: YouTubeUnavailableException) {
                throw unavailable
            } catch (error: Throwable) {
                Log.w(TAG, "Fast YouTube probe unavailable; falling back to yt-dlp: ${error.message}")
            }
        }
        if (resolvedPlatform == Platform.INSTAGRAM) {
            InstagramMedia.probe(url)?.let { post ->
                return MediaProbe(
                    title = post.title,
                    thumbnail = post.images.firstOrNull(),
                    durationSeconds = 0L,
                    language = null,
                    videoHeights = emptyList(),
                    audioBitrates = emptyList(),
                    manualSubtitles = emptySet(),
                    automaticCaptions = emptySet(),
                    captionLanguages = emptyList(),
                    defaultCaptionLanguage = null,
                    webpageUrl = url,
                    imageCount = post.images.size
                )
            }
        }
        ensureReady(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--skip-download")
            addOption("--no-playlist")
            addOption("--ignore-config")
            addOption("--no-warnings")
            addOption("--socket-timeout", "15")
            addOption("--no-check-formats")
            if (resolvedPlatform == Platform.YOUTUBE) {
                addOption("--extractor-args", "youtube:player_client=visionos")
            }
        }
        startOperation()
        val processId = "probe-${System.nanoTime()}"
        val watchdog = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            kotlinx.coroutines.delay(PROBE_TIMEOUT_MS)
            YoutubeDL.getInstance().destroyProcessById(processId)
        }
        Log.d(TAG, "Probing link")
        return try {
            val response = YoutubeDL.getInstance().execute(request, processId, null)
            val probe = MediaProbeParser.parse(response.out)
            probeCache[url] = CachedProbe(response.out, System.currentTimeMillis(), probe)
            Log.d(TAG, "Probe done: ${probe.videoHeights.size} qualities, ${probe.captionLanguages} captions")
            probe
        } catch (error: Throwable) {
            if (error is YoutubeDL.CanceledException) {
                throw IllegalStateException("Reading the video timed out. Try again.", error)
            }
            if (resolvedPlatform == Platform.INSTAGRAM) {
                InstagramMedia.probeOembed(url)?.let { post ->
                    return MediaProbe(
                        title = post.title,
                        thumbnail = post.images.firstOrNull(),
                        durationSeconds = 0L,
                        language = null,
                        videoHeights = emptyList(),
                        audioBitrates = emptyList(),
                        manualSubtitles = emptySet(),
                        automaticCaptions = emptySet(),
                        captionLanguages = emptyList(),
                        defaultCaptionLanguage = null,
                        webpageUrl = url,
                        imageCount = post.images.size
                    )
                }
            }
            throw error
        } finally {
            watchdog.cancel()
        }
    }

    suspend fun download(
        context: Context,
        record: DownloadRecord,
        onProgress: (Int) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        startOperation()
        try {
            downloadInternal(context, record, onProgress)
        } finally {
            activeOperations.decrementAndGet()
        }
    }

    private suspend fun downloadInternal(
        context: Context,
        record: DownloadRecord,
        onProgress: (Int) -> Unit
    ): DownloadResult {
        Log.d(TAG, "Downloading ${record.platform.label} ${record.mediaType} ${record.quality ?: "best"}")
        val root = Storage.ensureRoot()
        val title = FileNaming.sanitizeTitle(record.title)
        val folder = record.folderPath?.let(::File)
            ?: FileNaming.uniqueFolder(root, record.platform, title)
        if (!folder.exists() && !folder.mkdirs()) {
            throw IllegalStateException("Could not create the Blaze folder")
        }

        val temp = File(folder, ".blaze-tmp-${record.id}")
        temp.deleteRecursively()
        if (!temp.mkdirs()) throw IllegalStateException("Could not create temporary folder")
        val processId = "blaze-${record.id}"
        var warning = record.warning?.takeIf { it.isNotBlank() }

        // YouTube extraction is redone by yt-dlp right before downloading so we
        // get its own download-safe links (the fast probe is only for the UI).
        var cachedInfo = if (record.platform == Platform.YOUTUBE) {
            null
        } else {
            cachedProbeFile(record.url, temp)
        }

        if (record.mediaType == MediaType.IMAGE) {
            return try {
                val imageSet = InstagramMedia.downloadImages(record.url, temp) { percent ->
                    onProgress((percent * 0.95f).toInt().coerceIn(0, 95))
                }
                val moved = imageSet.files.mapIndexed { index, file ->
                    val target = File(
                        folder,
                        "image-%02d.%s".format(index + 1, file.extension.ifBlank { "jpg" })
                    )
                    moveIntoPlace(file, target)
                    target
                }
                if (moved.isEmpty()) {
                    throw IllegalStateException("This Instagram post has no downloadable photos")
                }
                if (imageSet.files.size < imageSet.expectedCount) {
                    warning = appendWarning(
                        warning,
                        "Only ${imageSet.files.size} of ${imageSet.expectedCount} photos could be downloaded."
                    )
                }
                if (moved.isNotEmpty()) {
                    runCatching {
                        MediaScannerConnection.scanFile(
                            context,
                            moved.map { it.absolutePath }.toTypedArray(),
                            null,
                            null
                        )
                    }
                }
                writeMetadata(folder, record, warning)
                onProgress(100)
                DownloadResult(
                    folder = folder,
                    mainFile = moved.first(),
                    captionsFile = null,
                    warning = warning
                )
            } finally {
                temp.deleteRecursively()
            }
        }

        val expectedBytes = expectedDownloadBytes(cachedInfo, record.quality)
        val lastReported = AtomicInteger(0)
        val reportProgress: (Int) -> Unit = { value ->
            val previous = lastReported.getAndUpdate { current -> maxOf(current, value) }
            if (value > previous) onProgress(value)
        }

        ensureReady(context)
        return try {
            val mainFile = kotlinx.coroutines.coroutineScope {
                val monitor = if (expectedBytes != null) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            val downloaded = temp.walkTopDown()
                                .filter { it.isFile }
                                .sumOf { it.length() }
                            val percent = ((downloaded * 95L) / expectedBytes)
                                .toInt()
                                .coerceIn(1, 95)
                            reportProgress(percent)
                            kotlinx.coroutines.delay(500)
                        }
                    }
                } else {
                    null
                }
                try {
                    try {
                        if (record.mediaType == MediaType.VIDEO) {
                            downloadVideo(record, processId, temp, cachedInfo, reportProgress)
                        } else {
                            downloadAudio(record, processId, temp, cachedInfo, reportProgress)
                        }
                    } catch (error: Throwable) {
                        if (cachedInfo == null || error is YoutubeDL.CanceledException) throw error
                        Log.w(TAG, "Cached probe failed; retrying with a fresh extraction", error)
                        temp.deleteRecursively()
                        temp.mkdirs()
                        cachedInfo = null
                        if (record.mediaType == MediaType.VIDEO) {
                            downloadVideo(record, processId, temp, null, reportProgress)
                        } else {
                            downloadAudio(record, processId, temp, null, reportProgress)
                        }
                    }
                } finally {
                    monitor?.cancel()
                }
            }

            reportProgress(95)
            val captionsFile = if (
                record.captionsWanted &&
                record.platform == Platform.YOUTUBE &&
                !record.captionKey.isNullOrBlank()
            ) {
                val bundled = findCaptionFile(temp)
                if (bundled != null) {
                    bundled
                } else {
                    try {
                        downloadCaptionsWithRetry(record, processId, temp, cachedInfo) { percent ->
                            reportProgress(95 + (percent * 5 / 100).coerceIn(0, 5))
                        }
                    } catch (canceled: YoutubeDL.CanceledException) {
                        throw canceled
                    } catch (error: Throwable) {
                        warning = appendWarning(
                            warning,
                            "Media downloaded, but captions were unavailable: ${friendlyError(error)}"
                        )
                        null
                    }
                }
            } else {
                null
            }

            val mainExtension = if (record.mediaType == MediaType.VIDEO) {
                mainFile.extension.lowercase().ifBlank { "mp4" }
            } else {
                "m4a"
            }
            val finalMain = File(
                folder,
                if (record.mediaType == MediaType.VIDEO) "video.$mainExtension" else "audio.m4a"
            )
            moveIntoPlace(mainFile, finalMain)
            val finalCaptions = if (captionsFile != null) {
                val target = File(folder, "captions.srt")
                moveIntoPlace(captionsFile, target)
                target
            } else {
                null
            }
            ThumbnailStore.ensure(folder, record.thumbnail, record.url)
            writeMetadata(folder, record, warning)
            onProgress(100)

            DownloadResult(
                folder = folder,
                mainFile = finalMain,
                captionsFile = finalCaptions,
                warning = warning
            )
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun writeMetadata(folder: File, record: DownloadRecord, warning: String?) {
        runCatching {
            val metadata = JSONObject().apply {
                put("title", record.title)
                put("url", record.url)
                put("platform", record.platform.folder)
                put("thumbnail", record.thumbnail ?: JSONObject.NULL)
                put("mediaType", record.mediaType.name)
                put("quality", record.quality ?: JSONObject.NULL)
                put("captionLang", record.captionLang ?: JSONObject.NULL)
                put("warning", warning ?: JSONObject.NULL)
            }
            File(folder, "metadata.json").writeText(metadata.toString(2))
        }
    }

    fun cancel(recordId: Long) {
        YoutubeDL.getInstance().destroyProcessById(processId(recordId))
    }

    fun processId(recordId: Long): String = "blaze-$recordId"

    private fun downloadVideo(
        record: DownloadRecord,
        processId: String,
        temp: File,
        infoFile: File?,
        onProgress: (Int) -> Unit
    ): File {
        val request = YoutubeDLRequest(record.url).apply {
            infoFile?.let { addOption("--load-info-json", it.absolutePath) }
            addOption("--no-playlist")
            addOption("--ignore-config")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--no-warnings")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("--concurrent-fragments", "8")
            addOption("--merge-output-format", "mp4")
            addOption("--no-check-formats")
            if (record.platform == Platform.YOUTUBE) {
                addOption("--extractor-args", "youtube:player_client=visionos")
            }
            if (
                record.captionsWanted &&
                record.platform == Platform.YOUTUBE &&
                !record.captionKey.isNullOrBlank()
            ) {
                addOption("--ignore-errors")
                addOption("--sub-langs", record.captionKey)
                addOption("--sub-format", "srt/best")
                addOption("--convert-subs", "srt")
                if (record.captionAuto) addOption("--write-auto-subs") else addOption("--write-subs")
            }
            addOption("-f", videoFormat(record.quality))
            addOption("-o", File(temp, "video.%(ext)s").absolutePath)
            if (aria2cReady) {
                addOption("--downloader", "libaria2c.so")
                addOption(
                    "--downloader-args",
                    "libaria2c.so:-x16 -s16 -k1M --file-allocation=none --console-log-level=warn --summary-interval=1 --disable-ipv6=true"
                )
            }
        }
        Log.d(TAG, "Video request started")
        var lastProgress = -1
        YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
            if (progress.isFinite() && progress >= 0f) {
                val mapped = (progress * 0.95f).toInt().coerceIn(0, 95)
                if (mapped != lastProgress) {
                    lastProgress = mapped
                    onProgress(mapped)
                }
            }
        }

        Log.d(TAG, "Video request finished")
        val videoExtensions = setOf("mp4", "mkv", "webm", "mov")
        val file = temp.listFiles()
            ?.filter {
                it.isFile &&
                    it.name.startsWith("video.") &&
                    !it.name.contains("info.json") &&
                    it.extension.lowercase() in videoExtensions &&
                    !it.name.endsWith(".part")
            }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("Download finished but no video file was produced")
        return file
    }

    private fun downloadAudio(
        record: DownloadRecord,
        processId: String,
        temp: File,
        infoFile: File?,
        onProgress: (Int) -> Unit
    ): File {
        val request = YoutubeDLRequest(record.url).apply {
            infoFile?.let { addOption("--load-info-json", it.absolutePath) }
            addOption("--no-playlist")
            addOption("--ignore-config")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--no-warnings")
            addOption("--retries", "3")
            if (record.platform == Platform.YOUTUBE) {
                addOption("--extractor-args", "youtube:player_client=visionos")
            }
            addOption("-f", "ba/b")
            addOption("-x")
            addOption("--audio-format", "m4a")
            addOption("--audio-quality", "0")
            addOption("-o", File(temp, "audio.%(ext)s").absolutePath)
            if (aria2cReady) {
                addOption("--downloader", "libaria2c.so")
                addOption(
                    "--downloader-args",
                    "libaria2c.so:-x16 -s16 -k1M --file-allocation=none --console-log-level=warn --summary-interval=1 --disable-ipv6=true"
                )
            }
        }

        var lastProgress = -1
        YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
            if (progress.isFinite() && progress >= 0f) {
                val mapped = progress.toInt().coerceIn(0, 94)
                if (mapped != lastProgress) {
                    lastProgress = mapped
                    onProgress(mapped)
                }
            }
        }

        val file = temp.listFiles()
            ?.filter { it.isFile && it.name.startsWith("audio.") && !it.name.endsWith(".part") }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("Download finished but no audio file was produced")
        if (file.extension.lowercase() != "m4a") {
            throw IllegalStateException("Could not produce an M4A file (got ${file.extension})")
        }
        return file
    }

    private fun expectedDownloadBytes(infoFile: File?, quality: Int?): Long? {
        val text = infoFile?.takeIf { it.isFile }?.readText() ?: return null
        val formats = runCatching { JSONObject(text).optJSONArray("formats") }
            .getOrNull()
            ?: return null
        val cap = (quality ?: 720).coerceIn(144, 2160)
        var video: JSONObject? = null
        var videoScore = -1L
        var audio: JSONObject? = null
        var audioScore = -1L
        for (index in 0 until formats.length()) {
            val format = formats.optJSONObject(index) ?: continue
            val size = formatSize(format)
            if (size <= 0L) continue
            val vcodec = format.optString("vcodec", "none")
            val acodec = format.optString("acodec", "none")
            if (vcodec != "none" && vcodec.isNotBlank()) {
                val height = format.optInt("height", 0)
                val width = format.optInt("width", 0)
                if (VideoQuality.matchesCap(width, height, cap)) {
                    val score = height.toLong() * 10_000_000L +
                        (if (vcodec.startsWith("avc1")) 1_000_000L else 0L) +
                        format.optLong("tbr", 0L) * 1_000L
                    if (score > videoScore) {
                        video = format
                        videoScore = score
                    }
                }
            } else if (vcodec == "none" && acodec != "none") {
                val score = format.optLong("abr", 0L) * 1_000L +
                    if (acodec.startsWith("mp4a")) 1_000_000L else 0L
                if (score > audioScore) {
                    audio = format
                    audioScore = score
                }
            }
        }
        val videoSize = video?.let(::formatSize) ?: 0L
        val audioSize = audio?.let(::formatSize) ?: 0L
        val total = videoSize + audioSize
        return total.takeIf { it > 0L }
    }

    private fun formatSize(format: JSONObject): Long {
        val exact = format.optLong("filesize", 0L)
        if (exact > 0L) return exact
        return format.optDouble("filesize_approx", 0.0).toLong().coerceAtLeast(0L)
    }

    private fun cachedProbeFile(url: String, temp: File): File? {
        val cached = probeCache[url]
            ?.takeIf { System.currentTimeMillis() - it.at <= PROBE_CACHE_MS }
            ?.infoJson
            ?: return null
        val file = File(temp, "probe.info.json")
        return runCatching {
            file.writeText(cached)
            file
        }.getOrNull()
    }

    private fun findCaptionFile(folder: File): File? {
        return folder.listFiles()
            ?.filter {
                it.isFile &&
                    it.extension.equals("srt", ignoreCase = true) &&
                    it.length() > 0
            }
            ?.maxByOrNull { it.length() }
    }

    private fun downloadCaptionsWithRetry(
        record: DownloadRecord,
        processId: String,
        temp: File,
        infoFile: File?,
        onProgress: (Int) -> Unit
    ): File {
        var lastError: Throwable? = null
        for (attempt in 0 until 3) {
            try {
                return downloadCaptions(record, processId, temp, infoFile, onProgress)
            } catch (canceled: YoutubeDL.CanceledException) {
                throw canceled
            } catch (error: Throwable) {
                lastError = error
                if (attempt < 2) Thread.sleep(2_000L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("Captions could not be downloaded")
    }

    private fun downloadCaptions(
        record: DownloadRecord,
        processId: String,
        temp: File,
        infoFile: File?,
        onProgress: (Int) -> Unit
    ): File {
        val request = YoutubeDLRequest(record.url).apply {
            infoFile?.let { addOption("--load-info-json", it.absolutePath) }
            addOption("--skip-download")
            addOption("--no-playlist")
            addOption("--ignore-config")
            addOption("--no-mtime")
            addOption("--no-warnings")
            addOption("--sub-langs", record.captionKey.orEmpty())
            addOption("--sub-format", "srt/best")
            addOption("--convert-subs", "srt")
            addOption("--retry-sleep", "2")
            addOption("--extractor-retries", "3")
            addOption("--sleep-subtitles", "1")
            addOption("--no-check-formats")
            if (record.platform == Platform.YOUTUBE) {
                addOption("--extractor-args", "youtube:player_client=visionos")
            }
            if (record.captionAuto) addOption("--write-auto-subs") else addOption("--write-subs")
            addOption("-o", File(temp, "captions.%(ext)s").absolutePath)
        }

        temp.listFiles()
            ?.filter {
                it.isFile &&
                    it.name.startsWith("captions") &&
                    it.extension.equals("srt", ignoreCase = true)
            }
            ?.forEach { it.delete() }
        Log.d(TAG, "Caption request started (${record.captionKey})")
        var lastProgress = -1
        YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
            if (progress.isFinite() && progress >= 0f) {
                val mapped = progress.toInt().coerceIn(0, 100)
                if (mapped != lastProgress) {
                    lastProgress = mapped
                    onProgress(mapped)
                }
            }
        }

        Log.d(TAG, "Caption request finished")
        val candidates = temp.listFiles()
            ?.filter {
                it.isFile &&
                    it.name.startsWith("captions") &&
                    it.extension.equals("srt", ignoreCase = true)
            }
            .orEmpty()
        val chosen = candidates.maxByOrNull { it.length() }
            ?: throw IllegalStateException("No Arabic or English SRT track was returned")
        val target = File(temp, "captions.srt")
        if (chosen != target) {
            target.delete()
            if (!chosen.renameTo(target)) {
                chosen.copyTo(target, overwrite = true)
                chosen.delete()
            }
        }
        candidates.filter { it != target && it.exists() }.forEach { it.delete() }
        return target
    }

    private fun videoFormat(height: Int?): String = VideoQuality.formatSelector(height)

    private fun moveIntoPlace(source: File, target: File) {
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()
        if (source.renameTo(target)) return
        source.copyTo(target, overwrite = true)
        source.delete()
    }

    private fun currentVersion(context: Context): String? {
        return runCatching { YoutubeDL.getInstance().versionName(context) }.getOrNull()
            ?: runCatching { YoutubeDL.getInstance().version(context) }.getOrNull()
    }

    fun appendWarning(existing: String?, warning: String): String {
        return if (existing.isNullOrBlank()) warning else "$existing\n$warning"
    }

    fun friendlyError(error: Throwable): String {
        val message = error.message.orEmpty()
        val errorLine = message.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith("ERROR:", ignoreCase = true) }
            ?: message.lineSequence().lastOrNull { it.isNotBlank() }
            ?: error.javaClass.simpleName
        val cleaned = errorLine
            .replace(Regex("""/storage/emulated/\d+/blaze[^\s'\"]*"""), "the Blaze folder")
            .removePrefix("ERROR:")
            .removePrefix("ERROR")
            .trim()
            .take(700)
            .ifBlank { "Download failed" }
        if (
            cleaned.contains("Sign in to confirm you're not a bot", ignoreCase = true) ||
            cleaned.contains("--cookies-from-browser", ignoreCase = true) ||
            cleaned.contains("for the authentication", ignoreCase = true)
        ) {
            return "YouTube refused the request. Try again in a moment."
        }
        return cleaned
    }
}
