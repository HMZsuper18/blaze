package com.hamzah.blaze.compress

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.hamzah.blaze.data.CompressionMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Turns a Blaze-only HEVC + Opus file into a regular HEVC + AAC MP4 that other
 * galleries and players can open. Video is stream-copied (no quality loss) and
 * only the audio track is re-encoded.
 */
object Decompressor {
    private const val TAG = "BlazeCompress"

    suspend fun makeCompatible(
        context: Context,
        file: File
    ): Boolean = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext false
        val folder = file.parentFile ?: return@withContext false
        val output = File(folder, ".blaze-hevc-compat-${UUID.randomUUID()}.mp4")
        val startedAt = SystemClock.elapsedRealtime()
        try {
            val result = FfmpegCli.run(
                context.applicationContext,
                listOf(
                    "-hide_banner",
                    "-loglevel",
                    "error",
                    "-y",
                    "-i",
                    file.absolutePath,
                    "-nostdin",
                    "-map",
                    "0:v:0",
                    "-map",
                    "0:a:0?",
                    "-c:v",
                    "copy",
                    "-tag:v",
                    "hvc1",
                    "-c:a",
                    "aac",
                    "-profile:a",
                    "aac_low",
                    "-b:a",
                    "96k",
                    "-ac",
                    "2",
                    "-ar",
                    "48000",
                    output.absolutePath
                )
            )
            if (result.isFailure) {
                Log.w(TAG, "Decompress failed for ${file.name}: ${result.exceptionOrNull()?.message}")
                return@withContext false
            }
            if (!output.isFile || output.length() <= 0L) return@withContext false
            val encodedAt = SystemClock.elapsedRealtime()
            VideoProbe.invalidate(output)
            val outInfo = VideoProbe.videoInfo(output) ?: return@withContext false
            if (!outInfo.isHevc) return@withContext false
            if (!replaceOriginal(output, file)) return@withContext false
            VideoProbe.invalidate(file)
            CompressionMetadata.invalidate(file)
            CompressionMetadata.markCompressed(folder, false)
            Log.i(
                TAG,
                "Decompressed ${file.name} to compatible HEVC+AAC in " +
                    "${encodedAt - startedAt}ms (mux ${SystemClock.elapsedRealtime() - encodedAt}ms)"
            )
            true
        } finally {
            if (output.exists()) runCatching { output.delete() }
        }
    }

    private fun replaceOriginal(output: File, original: File): Boolean {
        val oldModified = original.lastModified()
        if (output.renameTo(original)) {
            if (oldModified > 0L) original.setLastModified(oldModified)
            return true
        }
        val folder = original.parentFile ?: return false
        val backup = File(folder, ".${original.name}.blaze-backup")
        if (backup.exists()) backup.delete()
        if (!original.renameTo(backup)) return false
        if (output.renameTo(original)) {
            backup.delete()
            if (oldModified > 0L) original.setLastModified(oldModified)
            return true
        }
        backup.renameTo(original)
        return false
    }
}
