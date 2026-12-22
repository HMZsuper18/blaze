package com.hamzah.blaze.transfer

import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaType
import java.io.File
import java.util.UUID

object TransferSelection {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val mimeByExtension = mapOf(
        "mp4" to "video/mp4",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "m4v" to "video/x-m4v",
        "3gp" to "video/3gpp",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "opus" to "audio/opus",
        "ogg" to "audio/ogg",
        "wav" to "audio/wav",
        "flac" to "audio/flac",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp"
    )

    fun buildSources(items: List<DownloadedMedia>): List<TransferSource> {
        val result = ArrayList<TransferSource>()
        for (item in items) {
            val files = if (item.mediaType == MediaType.IMAGE) {
                val images = item.folder.listFiles()
                    ?.asSequence()
                    ?.filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in imageExtensions }
                    ?.sortedBy { it.name }
                    ?.toList()
                    .orEmpty()
                images.ifEmpty { listOf(item.mainFile) }
            } else {
                listOf(item.mainFile)
            }
            for (file in files) {
                if (!file.isFile) continue
                result += TransferSource(
                    spec = TransferFileSpec(
                        id = UUID.randomUUID().toString(),
                        name = file.name,
                        size = file.length(),
                        mime = guessMime(file, item.mediaType),
                        lastModified = file.lastModified()
                    ),
                    file = file
                )
            }
        }
        return result
    }

    fun guessMime(file: File, mediaType: MediaType? = null): String {
        mimeByExtension[file.extension.lowercase()]?.let { return it }
        return when (mediaType) {
            MediaType.VIDEO -> "video/*"
            MediaType.AUDIO -> "audio/*"
            MediaType.IMAGE -> "image/*"
            null -> "application/octet-stream"
        }
    }
}
