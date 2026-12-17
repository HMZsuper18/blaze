package com.hamzah.blaze.compress

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.Uri
import android.util.Log
import com.hamzah.blaze.data.CompressionMetadata
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max

sealed interface CompressionOutcome {
    val fileName: String

    data class Compressed(
        override val fileName: String,
        val originalBytes: Long,
        val newBytes: Long
    ) : CompressionOutcome

    data class AlreadyHevc(override val fileName: String) : CompressionOutcome

    data class NoSavings(
        override val fileName: String,
        val outputBytes: Long
    ) : CompressionOutcome

    data class Failed(
        override val fileName: String,
        val message: String
    ) : CompressionOutcome
}

@OptIn(UnstableApi::class)
object VideoCompressor {
    private const val TAG = "BlazeCompress"
    private const val SAVINGS_THRESHOLD = 0.95

    @Volatile
    private var hevcEncoderAvailable: Boolean? = null

    fun isHevcEncoderAvailable(): Boolean {
        hevcEncoderAvailable?.let { return it }
        val available = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals(MediaFormatMime.HEVC, ignoreCase = true)
                }
            }
        }.getOrDefault(false)
        hevcEncoderAvailable = available
        return available
    }

    suspend fun compress(
        context: Context,
        file: File,
        onProgress: (Int) -> Unit = {}
    ): CompressionOutcome = withContext(Dispatchers.IO) {
        if (!file.isFile) {
            return@withContext CompressionOutcome.Failed(file.name, "File not found")
        }
        val originalSize = file.length()
        val info = VideoProbe.videoInfo(file)
            ?: return@withContext CompressionOutcome.Failed(file.name, "Could not read video")
        if (info.isHevc) return@withContext CompressionOutcome.AlreadyHevc(file.name)
        if (!isHevcEncoderAvailable()) {
            return@withContext CompressionOutcome.Failed(file.name, "No HEVC encoder on this device")
        }

        val plan = CompressionPlanner.plan(info, originalSize)
        if (!CompressionPlanner.shouldAttempt(info, originalSize)) {
            Log.i(TAG, "Skipping ${file.name}: already efficient")
            return@withContext CompressionOutcome.NoSavings(file.name, originalSize)
        }
        val output = File(
            file.parentFile ?: return@withContext CompressionOutcome.Failed(file.name, "No folder"),
            ".blaze-hevc-${UUID.randomUUID()}.mp4"
        )
        try {
            val directEligible = !plan.scaleToShortSide &&
                info.mime.equals("video/avc", ignoreCase = true) &&
                FfmpegCli.isAvailable(context)
            val export: Result<Unit> = if (directEligible) {
                val direct = ParallelTranscoder.transcode(
                    context,
                    file,
                    info,
                    output,
                    plan,
                    onProgress
                )
                if (direct.isSuccess) {
                    direct
                } else {
                    val error = direct.exceptionOrNull()
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    Log.w(
                        TAG,
                        "Parallel transcode unavailable for ${file.name}: ${error?.message}; using Media3",
                        error
                    )
                    if (output.exists()) runCatching { output.delete() }
                    runTransformer(context, file, output, plan, onProgress).map { }
                }
            } else {
                runTransformer(context, file, output, plan, onProgress).map { }
            }
            if (export.isFailure) {
                val error = export.exceptionOrNull()
                Log.w(TAG, "Transform failed for ${file.absolutePath}", error)
                val message = when (error) {
                    is ExportException -> "${error.errorCodeName}: ${error.message}"
                    else -> error?.message ?: "Transform failed"
                }
                return@withContext CompressionOutcome.Failed(file.name, message.take(240))
            }
            if (!output.isFile || output.length() <= 0L) {
                return@withContext CompressionOutcome.Failed(file.name, "Empty output")
            }
            VideoProbe.invalidate(output)
            val outInfo = VideoProbe.videoInfo(output)
            if (outInfo == null || !outInfo.isHevc) {
                return@withContext CompressionOutcome.Failed(file.name, "Output is not HEVC")
            }
            if (info.durationMs > 0 && outInfo.durationMs > 0) {
                val tolerance = max(2_000L, info.durationMs / 20L)
                if (kotlin.math.abs(outInfo.durationMs - info.durationMs) > tolerance) {
                    return@withContext CompressionOutcome.Failed(
                        file.name,
                        "Output duration does not match the source"
                    )
                }
            }
            val newSize = output.length()
            if (newSize >= originalSize * SAVINGS_THRESHOLD) {
                return@withContext CompressionOutcome.NoSavings(file.name, newSize)
            }
            if (!replaceOriginal(output, file)) {
                return@withContext CompressionOutcome.Failed(file.name, "Could not replace the file")
            }
            VideoProbe.invalidate(file)
            CompressionMetadata.invalidate(file)
            CompressionMetadata.markCompressed(
                file.parentFile,
                CompressionMetadata.hasBlazeOnlyAudio(file)
            )
            CompressionOutcome.Compressed(
                fileName = file.name,
                originalBytes = originalSize,
                newBytes = newSize
            )
        } finally {
            if (output.exists()) runCatching { output.delete() }
        }
    }

    private suspend fun runTransformer(
        context: Context,
        input: File,
        output: File,
        plan: CompressionPlan,
        onProgress: (Int) -> Unit
    ): Result<ExportResult> {
        val editedBuilder = EditedMediaItem.Builder(
            MediaItem.fromUri(Uri.fromFile(input))
        )
        if (plan.scaleToShortSide) {
            val presentation = Presentation
                .createForShortSide(CompressionPlanner.MAX_SHORT_SIDE)
                .copyWithUnsetSideRoundedTo(2)
            editedBuilder.setEffects(Effects(emptyList(), listOf(presentation)))
        }
        val edited = editedBuilder.build()

        val videoSettings = VideoEncoderSettings.Builder()
            .setBitrate(plan.videoBitrate)
            .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            .setiFrameIntervalSeconds(6f)
            .build()
        val audioSettings = AudioEncoderSettings.Builder()
            .setBitrate(96_000)
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
            .setRequestedVideoEncoderSettings(videoSettings)
            .setRequestedAudioEncoderSettings(audioSettings)
            .build()

        return withContext(Dispatchers.Main.immediate) {
            coroutineScope {
                val result = CompletableDeferred<Result<ExportResult>>()
                var transformer: Transformer? = null
                val listener = object : Transformer.Listener {
                    override fun onCompleted(
                        composition: Composition,
                        exportResult: ExportResult
                    ) {
                        result.complete(Result.success(exportResult))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        result.complete(Result.failure(exportException))
                    }
                }
                val created = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H265)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()
                transformer = created
                val holder = ProgressHolder()
                val poller = launch {
                    while (isActive) {
                        delay(350)
                        val state = runCatching { created.getProgress(holder) }.getOrNull()
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress.coerceIn(0, 100))
                        }
                    }
                }
                try {
                    runCatching {
                        created.start(edited, output.absolutePath)
                    }.onFailure { error ->
                        result.complete(Result.failure(error))
                    }
                    result.await()
                } finally {
                    poller.cancel()
                    runCatching { created.cancel() }
                }
            }
        }
    }

    /**
     * Replaces the original file with the finished temp file. On Android's
     * POSIX filesystem rename() replaces the target atomically; if a device
     * refuses that, fall back to a recoverable backup swap.
     */
    private fun replaceOriginal(output: File, original: File): Boolean {
        val oldModified = original.lastModified()
        if (output.renameTo(original)) {
            if (oldModified > 0) original.setLastModified(oldModified)
            return true
        }
        val folder = original.parentFile ?: return false
        val backup = File(folder, ".${original.name}.blaze-backup")
        if (backup.exists()) backup.delete()
        if (!original.renameTo(backup)) return false
        if (output.renameTo(original)) {
            backup.delete()
            if (oldModified > 0) original.setLastModified(oldModified)
            return true
        }
        backup.renameTo(original)
        return false
    }

    fun recoverFolder(folder: File) {
        folder.listFiles()?.forEach { entry ->
            if (!entry.isFile) return@forEach
            if (entry.name.startsWith(".blaze-hevc-")) {
                runCatching { entry.delete() }
            } else if (entry.name.endsWith(".blaze-backup")) {
                val originalName = entry.name
                    .removePrefix(".")
                    .removeSuffix(".blaze-backup")
                val original = File(folder, originalName)
                if (!original.exists()) {
                    runCatching { entry.renameTo(original) }
                } else {
                    runCatching { entry.delete() }
                }
            }
        }
    }

    private object MediaFormatMime {
        const val HEVC = "video/hevc"
    }
}
