package com.hamzah.blaze.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import io.github.anilbeesetti.nextlib.mediainfo.MediaThumbnailRetriever
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object ThumbnailStore {
    private val extensions = listOf("jpg", "webp", "png")
    private val audioExtensions = setOf("m4a", "mp3", "aac", "opus", "ogg", "wav", "flac")
    private val videoExtensions = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v")

    private lateinit var appContext: Context
    private lateinit var directory: File

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        synchronized(this) {
            if (::appContext.isInitialized) return
            appContext = context.applicationContext
            directory = File(appContext.filesDir, "thumbnails")
            directory.mkdirs()
        }
    }

    fun find(folder: File): File? {
        val existing = targetFiles(folder).firstOrNull { it.isFile && it.length() > 0 }
        if (existing != null) {
            removeLegacyThumbnails(folder)
            return existing
        }
        return migrateLegacyThumbnail(folder)
    }

    fun ensure(
        folder: File,
        url: String?,
        sourceUrl: String? = null,
        mediaFile: File? = null
    ): File? {
        find(folder)?.let { return it }
        return save(folder, url, sourceUrl)
            ?: saveEmbeddedArt(folder, mediaFile)
            ?: saveFrame(folder, mediaFile)
    }

    fun save(folder: File, url: String?, sourceUrl: String? = null): File? {
        find(folder)?.let { return it }
        val candidates = linkedSetOf<String>()
        if (!url.isNullOrBlank()) candidates += url
        youtubeId(sourceUrl)?.let { id ->
            candidates += "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
            candidates += "https://i.ytimg.com/vi/$id/sddefault.jpg"
            candidates += "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        }
        youtubeId(url)?.let { id ->
            candidates += "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
            candidates += "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        }
        for (candidate in candidates) {
            val saved = fetch(folder, candidate)
            if (saved != null) return saved
        }
        return null
    }

    fun delete(folder: File) {
        targetFiles(folder).forEach { if (it.exists()) it.delete() }
        removeLegacyThumbnails(folder)
    }

    fun migrateLegacy(root: File) {
        if (!root.isDirectory) return
        runCatching {
            root.walkTopDown()
                .filter { it.isDirectory }
                .forEach { migrateLegacyThumbnail(it) }
        }
    }

    private fun removeLegacyThumbnails(folder: File) {
        extensions.forEach { extension ->
            val legacy = File(folder, "thumbnail.$extension")
            if (!legacy.isFile) return@forEach
            if (legacy.delete()) {
                runCatching {
                    MediaScannerConnection.scanFile(
                        appContext,
                        arrayOf(legacy.absolutePath),
                        null,
                        null
                    )
                }
            }
        }
    }

    private fun migrateLegacyThumbnail(folder: File): File? {
        val legacy = extensions
            .map { File(folder, "thumbnail.$it") }
            .firstOrNull { it.isFile && it.length() > 0 }
            ?: return null
        val target = targetFile(folder, legacy.extension.lowercase())
        val moved = runCatching {
            target.parentFile?.mkdirs()
            if (legacy.renameTo(target)) {
                true
            } else {
                legacy.copyTo(target, overwrite = true)
                target.length() > 0
            }
        }.getOrDefault(false)
        if (!moved) return null
        if (legacy.exists()) legacy.delete()
        if (!legacy.exists()) {
            runCatching {
                MediaScannerConnection.scanFile(
                    appContext,
                    arrayOf(legacy.absolutePath),
                    null,
                    null
                )
            }
        }
        return target.takeIf { it.isFile && it.length() > 0 }
    }

    private fun saveEmbeddedArt(folder: File, mediaFile: File?): File? {
        val audio = preferredMedia(folder, mediaFile, audioExtensions)
            ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(audio.absolutePath)
            val picture = retriever.embeddedPicture ?: return null
            if (picture.size < 1000) return null
            val target = targetFile(folder, "jpg")
            FileOutputStream(target).use { output -> output.write(picture) }
            target.takeIf { it.length() > 1000 }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun saveFrame(folder: File, mediaFile: File?): File? {
        val video = preferredMedia(folder, mediaFile, videoExtensions)
            ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(video.absolutePath)
            val duration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
            val frame = retriever.getFrameAtTime(
                (duration / 10).coerceAtLeast(1L) * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            )
            if (frame != null) {
                saveThumbnailBitmap(folder, frame)
                    ?: saveFrameWithSoftwareDecoder(folder, video)
            } else {
                saveFrameWithSoftwareDecoder(folder, video)
            }
        } catch (_: Throwable) {
            saveFrameWithSoftwareDecoder(folder, video)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Fallback for devices whose system retriever cannot decode the video
     * (for example AV1 on Huawei phones). NextLib decodes the frame in
     * software with FFmpeg so the library still gets a real thumbnail.
     */
    private fun saveFrameWithSoftwareDecoder(folder: File, video: File): File? {
        val retriever = MediaThumbnailRetriever()
        return try {
            retriever.setDataSource(video.absolutePath)
            val duration = retriever.durationMillis
            val seekUs = if (duration > 0L) {
                (duration / 10).coerceAtLeast(1L) * 1000L
            } else {
                0L
            }
            val frame = retriever.getFrameAtTime(seekUs)
                ?: retriever.getFrameAtTime(0L)
                ?: retriever.getFrameAtIndex(0)
                ?: return null
            saveThumbnailBitmap(folder, frame)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun saveThumbnailBitmap(folder: File, frame: Bitmap): File? {
        val longest = maxOf(frame.width, frame.height).coerceAtLeast(1)
        val scale = 512f / longest
        val outputFrame = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                frame,
                (frame.width * scale).toInt().coerceAtLeast(1),
                (frame.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            frame
        }
        return try {
            val target = targetFile(folder, "jpg")
            FileOutputStream(target).use { output ->
                outputFrame.compress(Bitmap.CompressFormat.JPEG, 85, output)
            }
            target.takeIf { it.length() > 0 }
        } finally {
            if (outputFrame !== frame) outputFrame.recycle()
            frame.recycle()
        }
    }

    private fun fetch(folder: File, url: String): File? {
        return runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
            )
            try {
                if (connection.responseCode !in 200..299) return null
                val extension = when {
                    url.substringBefore('?').endsWith(".webp", true) -> "webp"
                    url.substringBefore('?').endsWith(".png", true) -> "png"
                    else -> "jpg"
                }
                val target = targetFile(folder, extension)
                val part = File(target.parentFile, target.name + ".part")
                connection.inputStream.use { input ->
                    part.outputStream().use { output -> input.copyTo(output) }
                }
                if (part.length() <= 1000) {
                    part.delete()
                    return null
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                target.takeIf { it.length() > 1000 }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun preferredMedia(
        folder: File,
        mediaFile: File?,
        extensions: Set<String>
    ): File? {
        if (
            mediaFile != null &&
            mediaFile.isFile &&
            mediaFile.extension.lowercase() in extensions
        ) {
            return mediaFile
        }
        return folder.listFiles()?.firstOrNull { file ->
            file.isFile && file.extension.lowercase() in extensions
        }
    }

    private fun targetFiles(folder: File): List<File> {
        return extensions.map { targetFile(folder, it) }
    }

    private fun targetFile(folder: File, extension: String): File {
        check(::directory.isInitialized) { "ThumbnailStore has not been initialized" }
        directory.mkdirs()
        return File(directory, "${key(folder)}.$extension")
    }

    private fun key(folder: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(folder.absolutePath.toByteArray(Charsets.UTF_8))
        return hash.take(16).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun youtubeId(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val match = Regex(
            """(?:youtu\.be/|v=|shorts/|embed/|live/)([A-Za-z0-9_-]{11})"""
        ).find(url) ?: return null
        return match.groupValues[1]
    }
}
