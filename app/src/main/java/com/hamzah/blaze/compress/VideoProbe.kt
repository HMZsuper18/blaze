package com.hamzah.blaze.compress

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class VideoTrackInfo(
    val mime: String,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val durationMs: Long,
    val bitrate: Int,
    val fps: Int = 30
) {
    val isHevc: Boolean get() = mime.equals("video/hevc", ignoreCase = true)
    val shortSide: Int get() = minOf(width, height).coerceAtLeast(1)
}

/**
 * Reads the first video track's metadata with MediaExtractor. Results are cached
 * by file path, size and modification time so the library UI can cheaply know
 * which videos still need HEVC compression.
 */
object VideoProbe {
    private data class CacheEntry(
        val size: Long,
        val modified: Long,
        val info: VideoTrackInfo?
    )

    private val videoExtensions = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v")
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    fun isVideoFile(file: File): Boolean =
        file.isFile && file.extension.lowercase() in videoExtensions

    fun videoInfo(file: File): VideoTrackInfo? {
        if (!file.isFile) return null
        val size = file.length()
        val modified = file.lastModified()
        cache[file.absolutePath]?.let { cached ->
            if (cached.size == size && cached.modified == modified) return cached.info
        }
        val info = runCatching { read(file) }.getOrNull()
        cache[file.absolutePath] = CacheEntry(size, modified, info)
        return info
    }

    fun isHevc(file: File): Boolean = videoInfo(file)?.isHevc == true

    fun invalidate(file: File) {
        cache.remove(file.absolutePath)
    }

    private fun read(file: File): VideoTrackInfo? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/")) continue
                val width = format.optInt(MediaFormat.KEY_WIDTH)
                val height = format.optInt(MediaFormat.KEY_HEIGHT)
                if (width <= 0 || height <= 0) continue
                val rotation = format.optInt(MediaFormat.KEY_ROTATION)
                val durationUs = format.optLong(MediaFormat.KEY_DURATION)
                val durationMs = (durationUs / 1000L).coerceAtLeast(0L)
                val trackBitrate = format.optInt(MediaFormat.KEY_BIT_RATE)
                val bitrate = if (trackBitrate > 0) {
                    trackBitrate
                } else if (durationMs > 0) {
                    ((file.length() * 8_000L) / durationMs).toInt()
                } else {
                    0
                }
                val fps = format.optInt(MediaFormat.KEY_FRAME_RATE).let { value ->
                    if (value in 1..120) value else 30
                }
                return VideoTrackInfo(
                    mime = mime,
                    width = width,
                    height = height,
                    rotationDegrees = ((rotation % 360) + 360) % 360,
                    durationMs = durationMs,
                    bitrate = bitrate,
                    fps = fps
                )
            }
        } finally {
            runCatching { extractor.release() }
        }
        return null
    }

    private fun MediaFormat.optInt(key: String): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(0) else 0

    private fun MediaFormat.optLong(key: String): Long =
        if (containsKey(key)) {
            runCatching { getLong(key) }
                .recoverCatching { getInteger(key).toLong() }
                .getOrDefault(0L)
        } else {
            0L
        }
}
