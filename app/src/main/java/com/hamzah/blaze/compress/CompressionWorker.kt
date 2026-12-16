package com.hamzah.blaze.compress

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.hamzah.blaze.download.Notifications
import com.hamzah.blaze.util.Formatters
import com.hamzah.blaze.util.Storage
import java.io.File

class CompressionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo =
        Notifications.compressionForeground(
            context = applicationContext,
            title = "Compressing videos",
            text = "Preparing…",
            progress = 0,
            indeterminate = true
        )

    override suspend fun doWork(): Result {
        val context = applicationContext
        Notifications.createChannels(context)
        if (!Storage.hasAccess(context)) {
            MediaCompression.finishRun(null)
            return Result.success()
        }
        val initial = MediaCompression.pendingPaths(context)
        if (initial.isEmpty()) {
            MediaCompression.finishRun(null)
            return Result.success()
        }

        var completed = 0
        var skipped = 0
        var failed = 0
        var savedBytes = 0L
        var total = initial.size
        var started = false
        MediaCompression.updateState {
            CompressionUiState(active = true, total = total)
        }
        try {
            while (!isStopped) {
                val pending = MediaCompression.pendingPaths(context)
                if (pending.isEmpty()) break
                total = completed + skipped + failed + pending.size
                val path = pending.first()
                val file = File(path)
                if (!file.isFile) {
                    MediaCompression.removePending(context, path)
                    continue
                }
                val folder = file.parentFile
                if (folder != null) VideoCompressor.recoverFolder(folder)

                val title = displayTitle(file)
                MediaCompression.updateState {
                    it.copy(
                        active = true,
                        currentTitle = title,
                        fileProgress = 0,
                        completed = completed,
                        total = total,
                        savedBytes = savedBytes,
                        failed = failed
                    )
                }
                if (!started) {
                    setForeground(
                        Notifications.compressionForeground(
                            context = context,
                            title = "Compressing videos",
                            text = "1 of $total • $title",
                            progress = 0,
                            indeterminate = false
                        )
                    )
                    started = true
                } else {
                    Notifications.updateCompressionProgress(
                        context,
                        "Compressing videos",
                        "${completed + 1} of $total • $title",
                        MediaCompression.state.value.overallProgress,
                        false
                    )
                }

                var lastNotification = 0L
                val outcome = VideoCompressor.compress(context, file) { percent ->
                    val state = MediaCompression.updateFileProgress(percent)
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastNotification >= 650 || percent >= 100) {
                        lastNotification = now
                        Notifications.updateCompressionProgress(
                            context,
                            "Compressing videos",
                            "${completed + 1} of $total • $title • $percent%",
                            state.overallProgress,
                            false
                        )
                    }
                }

                when (outcome) {
                    is CompressionOutcome.Compressed -> {
                        completed++
                        savedBytes += (outcome.originalBytes - outcome.newBytes).coerceAtLeast(0L)
                        Log.i(
                            TAG,
                            "Compressed ${file.absolutePath}: ${outcome.originalBytes} -> ${outcome.newBytes}"
                        )
                    }
                    is CompressionOutcome.AlreadyHevc -> {
                        skipped++
                    }
                    is CompressionOutcome.NoSavings -> {
                        skipped++
                        MediaCompression.markSkipped(context, file)
                        Log.i(TAG, "Kept original, no meaningful savings: ${file.name}")
                    }
                    is CompressionOutcome.Failed -> {
                        failed++
                        Log.w(TAG, "Could not compress ${file.name}: ${outcome.message}")
                    }
                }
                MediaCompression.removePending(context, path)
            }

            MediaCompression.finishRun(
                CompressionQueueSummary(
                    total = total,
                    compressed = completed,
                    skipped = skipped,
                    failed = failed,
                    savedBytes = savedBytes
                )
            )
            if (!isStopped && (completed > 0 || failed > 0)) {
                val summary = buildList {
                    if (completed > 0) {
                        add("Compressed $completed video${if (completed == 1) "" else "s"} • saved ${Formatters.bytes(savedBytes)}")
                    }
                    if (skipped > 0) add("$skipped already efficient")
                    if (failed > 0) add("$failed could not be compressed")
                }.joinToString(" • ")
                Notifications.compressionFinished(context, summary)
            }
            return Result.success()
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.e(TAG, "Compression queue failed", error)
            MediaCompression.finishRun(null)
            return Result.success()
        } finally {
            Notifications.cancelCompressionProgress(context)
        }
    }

    private fun displayTitle(file: File): String {
        val base = file.nameWithoutExtension
        if (base.equals("video", ignoreCase = true) || base.equals("audio", ignoreCase = true)) {
            return file.parentFile?.name ?: base
        }
        return base
    }

    companion object {
        private const val TAG = "BlazeCompress"
    }
}
