package com.hamzah.blaze.data

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks which library videos were compressed into Blaze's compact HEVC + Opus
 * MP4 profile, so the UI can offer decompression for playback in other apps.
 */
object CompressionMetadata {
    private const val KEY_COMPRESSED = "blazeCompressed"
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private data class CacheEntry(
        val size: Long,
        val modified: Long,
        val compressed: Boolean
    )

    fun isBlazeCompressed(item: DownloadedMedia): Boolean {
        if (item.mediaType != MediaType.VIDEO) return false
        val file = item.mainFile
        if (!file.isFile) return false
        val metadata = readMetadata(item.folder)
        if (metadata != null && metadata.optBoolean(KEY_COMPRESSED, false)) {
            return true
        }
        return hasBlazeOnlyAudio(file)
    }

    fun hasBlazeOnlyAudio(file: File): Boolean {
        if (!file.isFile) return false
        val size = file.length()
        val modified = file.lastModified()
        cache[file.absolutePath]?.let { cached ->
            if (cached.size == size && cached.modified == modified) return cached.compressed
        }
        val detected = runCatching { hasOpusAudioTrack(file) }.getOrNull()
            ?: runCatching { scanForOpusBox(file) }.getOrDefault(false)
        cache[file.absolutePath] = CacheEntry(size, modified, detected)
        return detected
    }

    fun markCompressed(folder: File?, compressed: Boolean) {
        if (folder == null || !folder.isDirectory) return
        val file = File(folder, "metadata.json")
        val metadata = runCatching {
            if (file.isFile) JSONObject(file.readText()) else JSONObject()
        }.getOrDefault(JSONObject())
        metadata.put(KEY_COMPRESSED, compressed)
        runCatching { file.writeText(metadata.toString(2)) }
    }

    fun invalidate(file: File) {
        cache.remove(file.absolutePath)
    }

    private fun readMetadata(folder: File): JSONObject? {
        val file = File(folder, "metadata.json")
        if (!file.isFile) return null
        return runCatching { JSONObject(file.readText()) }.getOrNull()
    }

    private fun hasOpusAudioTrack(file: File): Boolean? {
        val extractor = android.media.MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var foundAudio = false
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(android.media.MediaFormat.KEY_MIME)
                    ?: continue
                if (!mime.startsWith("audio/")) continue
                foundAudio = true
                if (mime.equals("audio/opus", ignoreCase = true)) return true
            }
            if (foundAudio) false else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun scanForOpusBox(file: File): Boolean {
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            if (length <= 0L) return false
            val headChunk = 256 * 1024
            val tailChunk = 4 * 1024 * 1024
            val firstLen = minOf(length, headChunk.toLong()).toInt()
            val first = ByteArray(firstLen)
            raf.seek(0)
            raf.readFully(first)
            if (containsOpusMarker(first)) return true
            if (length > firstLen) {
                val tailLen = minOf(length - firstLen, tailChunk.toLong()).toInt()
                val tail = ByteArray(tailLen)
                raf.seek(length - tailLen)
                raf.readFully(tail)
                if (containsOpusMarker(tail)) return true
            }
        }
        return false
    }

    private fun containsOpusMarker(bytes: ByteArray): Boolean {
        return indexOf(bytes, "dOps".toByteArray(Charsets.US_ASCII)) >= 0 ||
            indexOf(bytes, "OpusHead".toByteArray(Charsets.US_ASCII)) >= 0
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
