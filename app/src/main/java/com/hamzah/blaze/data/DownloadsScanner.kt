package com.hamzah.blaze.data

import android.content.Context
import com.hamzah.blaze.util.Platform
import com.hamzah.blaze.util.Storage
import com.hamzah.blaze.util.ThumbnailStore
import org.json.JSONObject
import java.io.File

object DownloadsScanner {
    private val videoExtensions = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v")
    private val audioExtensions = setOf("m4a", "mp3", "aac", "opus", "ogg", "wav", "flac")
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val mediaExtensions = videoExtensions + audioExtensions + imageExtensions

    private var cachedSignature: String? = null
    private var cachedItems: List<DownloadedMedia> = emptyList()

    fun scan(context: Context): List<DownloadedMedia> {
        val signature = scanSignature(context)
        if (signature == cachedSignature) return cachedItems
        val result = scanUncached(context)
        cachedSignature = signature
        cachedItems = result
        return result
    }

    private fun scanSignature(context: Context): String {
        val root = Storage.root()
        val directEnabled = SnaptubeImporter.isDirectLibraryEnabled(context)
        val sb = StringBuilder(512).append(directEnabled)
        if (root.isDirectory) {
            for (platform in Platform.entries) {
                if (platform == Platform.SNAPTUBE && !directEnabled) continue
                val platformDir = File(root, platform.folder)
                val folders = platformDir.listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.sortedBy { it.name }
                    .orEmpty()
                sb.append('|').append(platform.name)
                for (folder in folders) {
                    val files = folder.listFiles()
                        ?.filter { it.isFile && !it.name.startsWith(".") }
                        .orEmpty()
                    val main = mainFile(files)
                    sb.append(';').append(folder.name).append(':').append(folder.lastModified())
                    if (main != null) {
                        sb.append(':').append(main.length()).append(':').append(main.lastModified())
                    }
                    val meta = File(folder, "metadata.json")
                    if (meta.isFile) sb.append(':').append(meta.lastModified())
                }
            }
        }
        return sb.toString()
    }

    private fun mainFile(files: List<File>): File? {
        return files.firstOrNull { it.name == "video.mp4" }
            ?: files.firstOrNull { it.name == "audio.m4a" }
            ?: files.filter { it.extension.lowercase() in mediaExtensions }
                .maxByOrNull { it.length() }
    }

    private fun scanUncached(context: Context): List<DownloadedMedia> {
        val root = Storage.root()
        val items = mutableListOf<DownloadedMedia>()
        val directEnabled = SnaptubeImporter.isDirectLibraryEnabled(context)
        if (root.isDirectory) {
        for (platform in Platform.entries) {
            if (platform == Platform.SNAPTUBE && !directEnabled) continue
            val platformDir = File(root, platform.folder)
            if (!platformDir.isDirectory) continue
            val folders = platformDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                .orEmpty()

            for (folder in folders) {
                val files = folder.listFiles()
                    ?.filter { it.isFile && !it.name.startsWith(".") }
                    .orEmpty()
                val main = mainFile(files) ?: continue

                val extension = main.extension.lowercase()
                val mediaType = when (extension) {
                    in videoExtensions -> MediaType.VIDEO
                    in audioExtensions -> MediaType.AUDIO
                    else -> MediaType.IMAGE
                }
                val captions = files.firstOrNull {
                    it.name.equals("captions.srt", ignoreCase = true) ||
                        it.name.equals("captions.vtt", ignoreCase = true)
                }
                val lastModified = main.lastModified()
                val metadata = readMetadata(folder)
                val thumbnail = metadata?.optString("thumbnail")?.takeIf { it.isNotBlank() }
                val imageFiles = files.filter { it.extension.lowercase() in imageExtensions }
                val imageCount = imageFiles.size

                items += DownloadedMedia(
                    folder = folder,
                    platform = platform,
                    title = folder.name,
                    mainFile = main,
                    captionsFile = captions,
                    mediaType = mediaType,
                    size = if (mediaType == MediaType.IMAGE) {
                        imageFiles.sumOf { it.length() }
                    } else {
                        main.length()
                    },
                    lastModified = lastModified,
                    thumbnailUrl = thumbnail,
                    thumbnailFile = if (mediaType == MediaType.IMAGE) {
                        main
                    } else {
                        ThumbnailStore.peek(folder)
                    },
                    sourceUrl = metadata?.optString("url")?.takeIf { it.isNotBlank() },
                    progress = metadata?.toProgress(),
                    imageCount = imageCount
                )
            }
        }
        }

        if (directEnabled) {
            val direct = SnaptubeImporter.directItems(context)
            if (direct.isNotEmpty()) {
                val directTitles = direct.map { it.title.trim().lowercase() }.toSet()
                val directContent = direct.map { it.mediaType to it.size }.toSet()
                items.removeAll { item ->
                    item.platform == Platform.SNAPTUBE &&
                        !item.directSource &&
                        (
                            item.title.trim().lowercase() in directTitles ||
                                (item.mediaType to item.size) in directContent
                            )
                }
            }
            items += direct
        }
        return items.sortedByDescending { it.lastModified }
    }

    private fun readMetadata(folder: File): JSONObject? {
        val file = File(folder, "metadata.json")
        if (!file.isFile) return null
        return runCatching { JSONObject(file.readText()) }.getOrNull()
    }
}
