package com.hamzah.blaze.transfer

import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaType
import java.io.File
import java.util.UUID

object TransferSelection {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val captionExtensions = setOf("srt", "vtt")
    private val thumbnailExtensions = setOf("jpg", "jpeg", "png", "webp")
    private val ignoredExtensions = setOf("part", "tmp")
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
        "webp" to "image/webp",
        "srt" to "application/x-subrip",
        "vtt" to "text/vtt",
        "json" to "application/json",
        "txt" to "text/plain"
    )

    private data class ItemEntry(
        val file: File,
        val name: String,
        val role: String
    )

    fun buildSources(items: List<DownloadedMedia>): List<TransferSource> {
        val result = ArrayList<TransferSource>()
        for (item in items) {
            result += buildItemSources(item)
        }
        return result
    }

    private fun buildItemSources(item: DownloadedMedia): List<TransferSource> {
        val main = item.mainFile
        if (!main.isFile || main.name.startsWith(".")) return emptyList()

        val groupId = UUID.randomUUID().toString()
        val rawGroupName = if (item.directSource) {
            item.title
        } else {
            item.folder.name.ifBlank { item.title }
        }
        val groupName = TransferProtocol.safeDisplayName(
            rawGroupName.ifBlank { item.title.ifBlank { main.nameWithoutExtension } },
            fallback = "Blaze media"
        )

        val entries = ArrayList<ItemEntry>()
        val seenPaths = HashSet<String>()
        val usedNames = HashSet<String>()
        val usedNamesLower = HashSet<String>()

        fun pathKey(file: File): String =
            runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

        fun add(file: File, desiredName: String, role: String): Boolean {
            if (!file.isFile) return false
            if (!seenPaths.add(pathKey(file))) return false
            val base = TransferProtocol.safeDisplayName(desiredName)
            val name = TransferProtocol.uniqueName(base, usedNames)
            usedNames += name
            usedNamesLower += name.lowercase()
            entries += ItemEntry(file = file, name = name, role = role)
            return true
        }

        // The media file always comes first and owns the item folder.
        add(main, main.name, TransferFileRole.MAIN)

        // Use the sidecars the player itself uses first, with the names the
        // library scanner recognizes on the receiving device.
        item.captionsFile?.takeIf { it.isFile }?.let { caption ->
            val ext = caption.extension.lowercase()
            val targetName = if (ext in captionExtensions) "captions.$ext" else caption.name
            add(caption, targetName, TransferFileRole.CAPTION)
        }
        item.thumbnailFile?.takeIf { it.isFile }?.let { thumbnail ->
            val ext = normalizedThumbnailExtension(thumbnail.extension)
            add(thumbnail, "thumbnail.$ext", TransferFileRole.THUMBNAIL)
        }

        // Bring every other file stored with the item: album images, local
        // thumbnails, captions, metadata and any additional attachments.
        val folderFiles = item.folder.listFiles()
            ?.asSequence()
            ?.filter { isAttachmentCandidate(it) }
            ?.sortedBy { it.name.lowercase() }
            ?.toList()
            .orEmpty()

        for (file in folderFiles) {
            val ext = file.extension.lowercase()
            val lowerName = file.name.lowercase()
            val role = when {
                lowerName == "metadata.json" -> TransferFileRole.METADATA
                ext in captionExtensions -> TransferFileRole.CAPTION
                lowerName.startsWith("thumbnail.") && ext in thumbnailExtensions -> TransferFileRole.THUMBNAIL
                else -> TransferFileRole.ATTACHMENT
            }
            val desiredName = when (role) {
                TransferFileRole.CAPTION -> {
                    val canonical = "captions.$ext"
                    if (canonical.lowercase() !in usedNamesLower) canonical else file.name
                }
                TransferFileRole.THUMBNAIL -> {
                    val canonical = "thumbnail.${normalizedThumbnailExtension(ext)}"
                    if (canonical.lowercase() !in usedNamesLower) canonical else file.name
                }
                else -> file.name
            }
            add(file, desiredName, role)
        }

        return entries.map { entry ->
            TransferSource(
                spec = TransferFileSpec(
                    id = UUID.randomUUID().toString(),
                    name = entry.name,
                    size = entry.file.length(),
                    mime = guessMime(entry.file, item.mediaType),
                    lastModified = entry.file.lastModified(),
                    groupId = groupId,
                    groupName = groupName,
                    role = entry.role
                ),
                file = entry.file
            )
        }
    }

    private fun isAttachmentCandidate(file: File): Boolean {
        if (!file.isFile || file.name.startsWith(".")) return false
        val lower = file.name.lowercase()
        val ext = file.extension.lowercase()
        if (ext in ignoredExtensions) return false
        if (lower.endsWith(".part") || lower.endsWith(".tmp")) return false
        return true
    }

    private fun normalizedThumbnailExtension(extension: String): String {
        val ext = extension.lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "jpg"
            "png" -> "png"
            "webp" -> "webp"
            else -> "jpg"
        }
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
