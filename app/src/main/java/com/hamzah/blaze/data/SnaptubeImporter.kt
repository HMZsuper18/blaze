package com.hamzah.blaze.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.StatFs
import android.util.Log
import com.hamzah.blaze.util.FileNaming
import com.hamzah.blaze.util.Platform
import com.hamzah.blaze.util.Storage
import com.hamzah.blaze.util.ThumbnailStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object SnaptubeImporter {
    private const val TAG = "BlazeSnaptube"
    private const val PREFS = "blaze_snaptube"
    private const val LEDGER = "imported_sources"
    private const val DISMISSED = "recommendation_dismissed"
    private const val RUNNING = "import_running"
    private const val SHOW_LIBRARY = "show_direct_library"

    private val videoExtensions = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v")
    private val audioExtensions = setOf("m4a", "mp3", "aac", "opus", "ogg", "wav", "flac")
    private val captionExtensions = setOf("srt", "vtt")
    private val qualitySuffix = Regex(
        """\s*\((?:[0-9]{3,4}P(?:_(?:[0-9]+FPS|HD|SD))?|MP3|MP4|HD|SD|4K|8K|JPG)\)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val duplicateSuffix = Regex("""\s\(\d+\)$""")

    @Volatile
    private var directModePrepared = false

    data class Stats(
        val available: Boolean,
        val pendingVideos: Int,
        val pendingAudio: Int,
        val pendingCaptions: Int,
        val totalVideos: Int,
        val totalAudio: Int,
        val totalCaptions: Int,
        val totalBytes: Long
    ) {
        val pendingItems: Int get() = pendingVideos + pendingAudio
        val hasPending: Boolean get() = pendingItems > 0 || pendingCaptions > 0
    }

    data class SnaptubeMeta(
        val path: String,
        val title: String,
        val url: String?,
        val cover: String?
    )

    data class ImportSummary(
        val videos: Int,
        val audio: Int,
        val captions: Int,
        val failed: Int
    )

    private fun sourceRoot(): File =
        File(Environment.getExternalStorageDirectory(), "snaptube/download")

    private fun videoDir(): File = File(sourceRoot(), "SnapTube Video")
    private fun audioDir(): File = File(sourceRoot(), "SnapTube Audio")
    private fun captionDir(): File = File(videoDir(), "subtitle and CC")
    private fun destinationRoot(): File = Storage.root()

    fun stats(context: Context): Stats {
        val videos = listMedia(videoDir(), videoExtensions)
        val audio = listMedia(audioDir(), audioExtensions)
        val captions = listMedia(captionDir(), captionExtensions, recursive = true)
        return Stats(
            available = videos.isNotEmpty() || audio.isNotEmpty() || captions.isNotEmpty(),
            pendingVideos = 0,
            pendingAudio = 0,
            pendingCaptions = 0,
            totalVideos = videos.size,
            totalAudio = audio.size,
            totalCaptions = captions.size,
            totalBytes = 0L
        )
    }

    fun directItems(context: Context): List<DownloadedMedia> {
        val metas = runCatching {
            metadata(context).associateBy { it.path }
        }.getOrDefault(emptyMap())
        val captionGroups = listMedia(captionDir(), captionExtensions, recursive = true)
            .groupBy { it.parentFile?.name.orEmpty() }
            .filterKeys { it.isNotBlank() }
        val captionsByTitle = captionGroups.entries
            .groupBy({ titleFromBase(it.key) }, { it.value })
            .mapValues { it.value.flatten() }

        val items = mutableListOf<DownloadedMedia>()
        listOf(
            videoDir() to videoExtensions,
            audioDir() to audioExtensions
        ).forEach { (directory, extensions) ->
            listMedia(directory, extensions).forEach { source ->
                val base = source.nameWithoutExtension
                val fallbackTitle = titleFromBase(base)
                val meta = metas[source.absolutePath]
                val title = meta?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
                val indexDir = indexFolder(context, source)
                val sourceCaptions = captionGroups[base]
                    ?: captionsByTitle[fallbackTitle].orEmpty()
                val savedCaptions = listOf("captions.srt", "captions.vtt")
                    .map { File(indexDir, it) }
                    .firstOrNull { it.isFile && it.length() > 0 }
                val extension = source.extension.lowercase()
                items += DownloadedMedia(
                    folder = indexDir,
                    platform = Platform.SNAPTUBE,
                    title = title,
                    mainFile = source,
                    captionsFile = chooseCaption(sourceCaptions) ?: savedCaptions,
                    mediaType = if (extension in videoExtensions) {
                        MediaType.VIDEO
                    } else {
                        MediaType.AUDIO
                    },
                    size = source.length(),
                    lastModified = source.lastModified(),
                    thumbnailUrl = meta?.cover?.takeIf { it.isNotBlank() },
                    thumbnailFile = ThumbnailStore.find(indexDir),
                    sourceUrl = meta?.url?.takeIf { it.isNotBlank() },
                    progress = PlaybackProgressStore.read(indexDir),
                    openFolder = source.parentFile ?: directory,
                    directSource = true
                )
            }
        }
        return items
    }

    fun prepareDirectMode(context: Context) {
        if (directModePrepared || !Storage.hasAccess(context)) return
        synchronized(this) {
            if (directModePrepared) return
            hideImportedFromGallery(context)
            removeLegacyCopies(context)
            directModePrepared = true
        }
    }

    private fun removeLegacyCopies(context: Context) {
        val root = File(destinationRoot(), Platform.SNAPTUBE.folder)
        if (!root.isDirectory) return
        val sources = listMedia(videoDir(), videoExtensions) +
            listMedia(audioDir(), audioExtensions)
        val byContent = sources.groupBy { it.extension.lowercase() to it.length() }
        val byTitle = sources.groupBy {
            titleFromBase(it.nameWithoutExtension).trim().lowercase()
        }
        val assignments = CollectionsStore.assignments(context)
        var removed = 0
        var migrated = 0
        root.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.forEach { folder ->
                val main = mainMedia(folder)
                val originalTitle = titleFromBase(folder.name.replace(duplicateSuffix, ""))
                    .trim()
                    .lowercase()
                val source = if (main != null) {
                    val candidates = byContent[main.extension.lowercase() to main.length()].orEmpty()
                    candidates.firstOrNull {
                        titleFromBase(it.nameWithoutExtension)
                            .equals(originalTitle, ignoreCase = true)
                    } ?: candidates.singleOrNull()
                } else {
                    byTitle[originalTitle]?.firstOrNull()
                } ?: return@forEach

                val indexDir = indexFolder(context, source)
                listOf("captions.srt", "captions.vtt").forEach { name ->
                    val from = File(folder, name)
                    val to = File(indexDir, name)
                    if (from.isFile && !to.exists()) {
                        runCatching { from.copyTo(to, overwrite = false) }
                    }
                }
                val oldProgress = PlaybackProgressStore.read(folder)
                if (oldProgress != null && PlaybackProgressStore.read(indexDir) == null) {
                    PlaybackProgressStore.save(
                        indexDir,
                        oldProgress.positionMs,
                        oldProgress.durationMs
                    )
                    migrated++
                }
                assignments[folder.absolutePath]?.let { collectionId ->
                    CollectionsStore.assign(context, indexDir.absolutePath, collectionId)
                    CollectionsStore.assign(context, folder.absolutePath, null)
                    migrated++
                }
                if (runCatching { folder.deleteRecursively() }.getOrDefault(false)) {
                    ThumbnailStore.delete(folder)
                    main?.let {
                        runCatching {
                            MediaScannerConnection.scanFile(
                                context,
                                arrayOf(it.absolutePath),
                                null,
                                null
                            )
                        }
                    }
                    removed++
                }
            }
        if (removed > 0 || migrated > 0) {
            Log.i(
                TAG,
                "Direct SnapTube mode: removed $removed copied folder(s), migrated $migrated item(s)"
            )
        }
    }

    private fun indexFolder(context: Context, source: File): File {
        val directory = File(context.filesDir, "snaptube-index")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(source.absolutePath.toByteArray(Charsets.UTF_8))
        val key = digest.take(16).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(directory, key).apply { mkdirs() }
    }

    fun isDirectLibraryEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(SHOW_LIBRARY, true)

    fun setDirectLibraryEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(SHOW_LIBRARY, enabled)
            .apply()
    }

    fun isDismissed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(DISMISSED, false)

    fun dismissRecommendation(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(DISMISSED, true).apply()
    }

    fun isRunning(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(RUNNING, false)

    fun setRunning(context: Context, running: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(RUNNING, running).apply()
    }

    suspend fun import(
        context: Context,
        onProgress: (done: Int, total: Int, label: String) -> Unit
    ): ImportSummary = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ledger = prefs.getStringSet(LEDGER, emptySet()).orEmpty().toMutableSet()
        deduplicateImportedCopies()
        hideImportedFromGallery(context)
        val videos = listMedia(videoDir(), videoExtensions)
        val audio = listMedia(audioDir(), audioExtensions)
        val captionGroups = listMedia(captionDir(), captionExtensions, recursive = true)
            .groupBy { it.parentFile?.name.orEmpty() }
            .filterKeys { it.isNotBlank() }

        val pendingVideos = videos.filter { it.absolutePath !in ledger }
        val pendingAudio = audio.filter { it.absolutePath !in ledger }
        val pendingCaptions = captionGroups.values.flatten()
            .filter { it.absolutePath !in ledger }
        val estimatedBytes = (pendingVideos + pendingAudio + pendingCaptions)
            .sumOf { it.length() }
        destinationRoot().mkdirs()
        val available = runCatching {
            StatFs(destinationRoot().absolutePath).availableBytes
        }.getOrDefault(Long.MAX_VALUE)
        if (available < estimatedBytes + 50L * 1024L * 1024L) {
            throw IllegalStateException("Not enough free storage for the Snaptube import")
        }

        val sourceMeta = metadata(context).associateBy { it.path }
        val targets = mutableMapOf<String, File>()
        var copiedVideos = 0
        var copiedAudio = 0
        var copiedCaptions = 0
        var failed = 0
        var done = 0
        val total = videos.size + audio.size + captionGroups.size

        for (source in videos) {
            currentCoroutineContext().ensureActive()
            val base = source.nameWithoutExtension
            try {
                val existing = findExistingFor(source)
                if (source.absolutePath in ledger && existing != null) {
                    targets[base] = existing
                    done++
                    onProgress(done, total, "Skipping ${source.name}")
                    continue
                }
                if (existing != null) {
                    targets[base] = existing
                    ledger += source.absolutePath
                    done++
                    onProgress(done, total, "Skipping ${source.name}")
                    continue
                }

                val target = FileNaming.uniqueFolder(
                    destinationRoot(),
                    Platform.SNAPTUBE,
                    titleFromBase(base)
                )
                target.mkdirs()
                val output = File(target, "video.${source.extension.lowercase()}")
                copyFile(source, output)
                val meta = sourceMeta[source.absolutePath]
                if (meta != null) {
                    ThumbnailStore.ensure(target, meta.cover, meta.url)
                    writeImportedMetadata(target, meta, source)
                }
                ledger += source.absolutePath
                persistLedger(prefs, ledger)
                targets[base] = target
                copiedVideos++
                done++
                onProgress(done, total, "Copying ${source.name}")
            } catch (error: Throwable) {
                failed++
                done++
                onProgress(done, total, "Skipped ${source.name}")
            }
        }

        for (source in audio) {
            currentCoroutineContext().ensureActive()
            val base = source.nameWithoutExtension
            try {
                val existing = findExistingFor(source)
                if (source.absolutePath in ledger && existing != null) {
                    done++
                    onProgress(done, total, "Skipping ${source.name}")
                    continue
                }
                if (existing != null) {
                    ledger += source.absolutePath
                    done++
                    onProgress(done, total, "Skipping ${source.name}")
                    continue
                }
                val target = FileNaming.uniqueFolder(
                    destinationRoot(),
                    Platform.SNAPTUBE,
                    titleFromBase(base)
                )
                target.mkdirs()
                val output = File(target, "audio.${source.extension.lowercase()}")
                copyFile(source, output)
                val meta = sourceMeta[source.absolutePath]
                if (meta != null) {
                    ThumbnailStore.ensure(target, meta.cover, meta.url)
                    writeImportedMetadata(target, meta, source)
                }
                ledger += source.absolutePath
                persistLedger(prefs, ledger)
                copiedAudio++
                done++
                onProgress(done, total, "Copying ${source.name}")
            } catch (error: Throwable) {
                failed++
                done++
                onProgress(done, total, "Skipped ${source.name}")
            }
        }

        for ((base, files) in captionGroups) {
            currentCoroutineContext().ensureActive()
            try {
                val target = targets[base] ?: findExistingTarget(base)
                val alreadyHasCaptions = target != null && (
                    File(target, "captions.srt").exists() ||
                        File(target, "captions.vtt").exists()
                    )
                if (target != null && !alreadyHasCaptions) {
                    val chosen = chooseCaption(files)
                    if (chosen != null) {
                        val output = File(
                            target,
                            if (chosen.extension.equals("srt", true)) "captions.srt" else "captions.vtt"
                        )
                        copyFile(chosen, output)
                        copiedCaptions++
                    }
                }
            } catch (error: Throwable) {
                failed++
            } finally {
                files.forEach { ledger += it.absolutePath }
                persistLedger(prefs, ledger)
                done++
                onProgress(done, total, "Captions processed")
            }
        }

        prefs.edit().putStringSet(LEDGER, ledger).apply()
        hideImportedFromGallery(context)
        ImportSummary(copiedVideos, copiedAudio, copiedCaptions, failed)
    }

    private fun hideImportedFromGallery(context: Context) {
        val root = File(destinationRoot(), Platform.SNAPTUBE.folder)
        root.mkdirs()
        if (!root.isDirectory) return
        val marker = File(root, ".nomedia")
        if (!marker.exists()) {
            runCatching { marker.writeText("") }
        }
        if (marker.isFile) {
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(marker.absolutePath),
                    arrayOf("text/plain"),
                    null
                )
            }
        }

    }

    private fun listMedia(dir: File, extensions: Set<String>, recursive: Boolean = false): List<File> {
        if (!dir.isDirectory) return emptyList()
        val files = if (recursive) {
            dir.walkTopDown().filter { it.isFile }.toList()
        } else {
            dir.listFiles()?.filter { it.isFile }.orEmpty()
        }
        return files
            .filter { !it.name.startsWith(".") && it.extension.lowercase() in extensions }
            .filter { it.length() > 0 }
            .sortedBy { it.name.lowercase() }
    }

    private fun titleFromBase(base: String): String {
        return FileNaming.sanitizeTitle(base.replace(qualitySuffix, ""))
    }

    private fun findExistingFor(source: File): File? {
        findExistingTarget(source.nameWithoutExtension)?.let { return it }
        val root = File(destinationRoot(), Platform.SNAPTUBE.folder)
        if (!root.isDirectory) return null
        val size = source.length()
        if (size <= 0L) return null
        val extension = source.extension.lowercase()
        return root.listFiles()?.firstOrNull { folder ->
            folder.isDirectory && folder.listFiles()?.any { file ->
                file.isFile &&
                    file.extension.lowercase() == extension &&
                    file.length() == size
            } == true
        }
    }

    private fun findExistingTarget(base: String): File? {
        val title = titleFromBase(base)
        val root = File(destinationRoot(), Platform.SNAPTUBE.folder)
        if (!root.isDirectory) return null
        val exact = File(root, title)
        if (hasMedia(exact)) return exact
        return root.listFiles()
            ?.filter {
                it.isDirectory &&
                    (it.name == title || it.name.startsWith("$title (")) &&
                    hasMedia(it)
            }
            ?.minByOrNull { it.name }
    }

    private fun deduplicateImportedCopies(): Int {
        val root = File(destinationRoot(), Platform.SNAPTUBE.folder)
        if (!root.isDirectory) return 0
        val seen = mutableMapOf<String, File>()
        var removed = 0
        root.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedBy { it.name.lowercase() }
            ?.forEach { folder ->
                val main = mainMedia(folder) ?: return@forEach
                val key = buildString {
                    append(folder.name.replace(duplicateSuffix, "").trim().lowercase())
                    append('|')
                    append(main.extension.lowercase())
                    append('|')
                    append(main.length())
                }
                val kept = seen[key]
                if (kept == null) {
                    seen[key] = folder
                    return@forEach
                }
                mergeDuplicateContents(kept, folder)
                if (runCatching { folder.deleteRecursively() }.getOrDefault(false)) {
                    ThumbnailStore.delete(folder)
                    removed++
                }
            }
        if (removed > 0) {
            Log.i(TAG, "Removed $removed duplicate imported folder(s)")
        }
        return removed
    }

    private fun mergeDuplicateContents(keep: File, duplicate: File) {
        listOf("captions.srt", "captions.vtt", "metadata.json").forEach { name ->
            val target = File(keep, name)
            val source = File(duplicate, name)
            if (!target.exists() && source.isFile) {
                runCatching { source.copyTo(target, overwrite = false) }
            }
        }
    }

    private fun mainMedia(folder: File): File? {
        val files = folder.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        return files.firstOrNull { it.name.equals("video.mp4", true) }
            ?: files.firstOrNull { it.name.equals("audio.m4a", true) }
            ?: files.firstOrNull { it.extension.lowercase() in (videoExtensions + audioExtensions) }
    }

    private fun hasMedia(folder: File): Boolean {
        if (!folder.isDirectory) return false
        return folder.listFiles()?.any { file ->
            file.isFile && (
                file.extension.lowercase() in videoExtensions ||
                    file.extension.lowercase() in audioExtensions ||
                    file.extension.lowercase() in captionExtensions
                )
        } == true
    }

    fun metadata(context: Context): List<SnaptubeMeta> {
        val dbFile = File(sourceRoot().parentFile, "db/app_database.db")
        if (!dbFile.isFile) return emptyList()
        return runCatching {
            val db = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            try {
                db.query(
                    "history",
                    arrayOf("path", "title", "downloadUrl", "cover"),
                    null,
                    null,
                    null,
                    null,
                    null
                ).use { cursor ->
                    val items = mutableListOf<SnaptubeMeta>()
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(0) ?: continue
                        val title = cursor.getString(1) ?: File(path).nameWithoutExtension
                        val url = cursor.getString(2)
                        val cover = cursor.getString(3)
                        items += SnaptubeMeta(path, title, url, cover)
                    }
                    items
                }
            } finally {
                db.close()
            }
        }.getOrDefault(emptyList())
    }

    fun backfillThumbnails(context: Context) {
        prepareDirectMode(context)
        deduplicateImportedCopies()
        val index = metadata(context)
            .associateBy { titleFromBase(File(it.path).nameWithoutExtension) }
        if (index.isEmpty()) return
        val root = File(destinationRoot(), Platform.SNAPTUBE.folder)
        if (!root.isDirectory) return
        root.listFiles()?.forEach { folder ->
            if (!folder.isDirectory) return@forEach
            if (ThumbnailStore.find(folder) != null) return@forEach
            val key = folder.name.replace(Regex("""\s\(\d+\)$"""), "")
            val meta = index[key] ?: return@forEach
            if (!meta.cover.isNullOrBlank()) {
                ThumbnailStore.ensure(folder, meta.cover, meta.url)
                val main = folder.listFiles()?.firstOrNull {
                    it.isFile && it.extension.lowercase() in (videoExtensions + audioExtensions)
                }
                if (main != null) writeImportedMetadata(folder, meta, main)
            }
        }
    }

    private fun writeImportedMetadata(folder: File, meta: SnaptubeMeta, source: File) {
        runCatching {
            val mediaType = if (source.extension.lowercase() in videoExtensions) "VIDEO" else "AUDIO"
            val json = JSONObject().apply {
                put("title", meta.title)
                put("url", meta.url ?: JSONObject.NULL)
                put("platform", Platform.SNAPTUBE.folder)
                put("thumbnail", meta.cover ?: JSONObject.NULL)
                put("mediaType", mediaType)
            }
            File(folder, "metadata.json").writeText(json.toString(2))
        }
    }

    private fun chooseCaption(files: List<File>): File? {
        val sorted = files.sortedWith(
            compareBy<File>(
                { if (it.extension.equals("srt", true)) 0 else 1 },
                {
                    when {
                        it.name.contains("Arabic", true) || it.name.contains("_ar_", true) -> 0
                        it.name.contains("English", true) || it.name.contains("_en_", true) -> 1
                        else -> 2
                    }
                }
            )
        )
        return sorted.firstOrNull()
    }

    private fun persistLedger(
        prefs: android.content.SharedPreferences,
        ledger: Set<String>
    ) {
        prefs.edit().putStringSet(LEDGER, ledger.toSet()).apply()
    }

    private suspend fun copyFile(source: File, target: File) {
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        try {
            source.inputStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target.setLastModified(source.lastModified())
        } finally {
            part.delete()
        }
    }
}
