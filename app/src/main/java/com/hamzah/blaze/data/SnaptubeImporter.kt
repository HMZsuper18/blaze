package com.hamzah.blaze.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Log
import com.hamzah.blaze.util.FileNaming
import com.hamzah.blaze.util.Platform
import com.hamzah.blaze.util.Storage
import com.hamzah.blaze.util.ThumbnailStore
import java.io.File
import java.security.MessageDigest

object SnaptubeImporter {
    private const val TAG = "BlazeSnaptube"
    private const val PREFS = "blaze_snaptube"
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

    @Volatile
    private var metadataStamp: String? = null
    @Volatile
    private var metadataCache: List<SnaptubeMeta> = emptyList()
    private val indexFolderCache = java.util.concurrent.ConcurrentHashMap<String, File>()

    private data class SnaptubeMeta(
        val path: String,
        val title: String,
        val url: String?,
        val cover: String?
    )

    private fun sourceRoot(): File =
        File(Environment.getExternalStorageDirectory(), "snaptube/download")

    private fun videoDir(): File = File(sourceRoot(), "SnapTube Video")
    private fun audioDir(): File = File(sourceRoot(), "SnapTube Audio")
    private fun captionDir(): File = File(videoDir(), "subtitle and CC")
    private fun destinationRoot(): File = Storage.root()

    fun directItems(context: Context): List<DownloadedMedia> {
        val metas = runCatching {
            metadata().associateBy { it.path }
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
                    thumbnailFile = ThumbnailStore.peek(indexDir),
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
            deduplicateImportedCopies()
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
        val path = source.absolutePath
        indexFolderCache[path]?.let { cached -> if (cached.isDirectory) return cached }
        val directory = File(context.filesDir, "snaptube-index")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(source.absolutePath.toByteArray(Charsets.UTF_8))
        val key = digest.take(16).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(directory, key).apply { mkdirs() }.also { indexFolderCache[path] = it }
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

    private fun metadata(): List<SnaptubeMeta> {
        val dbFile = File(sourceRoot().parentFile, "db/app_database.db")
        if (!dbFile.isFile) return emptyList()
        val stamp = "${dbFile.length()}:${dbFile.lastModified()}"
        if (metadataStamp == stamp) return metadataCache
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
        }.onSuccess { loaded ->
            metadataStamp = stamp
            metadataCache = loaded
        }.getOrDefault(emptyList())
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
}
