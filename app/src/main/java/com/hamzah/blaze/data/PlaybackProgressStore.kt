package com.hamzah.blaze.data

import org.json.JSONObject
import java.io.File

object PlaybackProgressStore {
    private const val METADATA_FILE = "metadata.json"

    private val lock = Any()

    fun read(folder: File): PlaybackProgress? = synchronized(lock) {
        readLocked(folder)
    }

    fun save(folder: File, positionMs: Long, durationMs: Long) {
        synchronized(lock) {
            if (positionMs <= 0L || !folder.isDirectory) return
            val file = File(folder, METADATA_FILE)
            val metadata = runCatching {
                if (file.isFile) JSONObject(file.readText()) else JSONObject()
            }.getOrDefault(JSONObject())

            val knownDuration = metadata.optLong("durationMs", 0L)
            val effectiveDuration = if (durationMs > 0L) durationMs else knownDuration
            if (effectiveDuration <= 0L) return

            val effectivePosition = positionMs.coerceIn(0L, effectiveDuration)
            metadata.put("watchedMs", effectivePosition)
            metadata.put("durationMs", effectiveDuration)
            metadata.put("progressUpdatedAt", System.currentTimeMillis())

            runCatching { file.writeText(metadata.toString(2)) }
        }
    }

    private fun readLocked(folder: File): PlaybackProgress? {
        val file = File(folder, METADATA_FILE)
        if (!file.isFile) return null
        val metadata = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        return metadata.toProgress()
    }
}

fun JSONObject.toProgress(): PlaybackProgress? {
    val position = optLong("watchedMs", 0L)
    val duration = optLong("durationMs", 0L)
    if (position <= 0L || duration <= 0L) return null
    return PlaybackProgress(
        positionMs = position.coerceIn(0L, duration),
        durationMs = duration,
        updatedAt = optLong("progressUpdatedAt", 0L)
    )
}
