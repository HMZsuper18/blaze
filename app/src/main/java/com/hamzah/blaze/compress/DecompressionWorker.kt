package com.hamzah.blaze.compress

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.hamzah.blaze.download.Notifications
import com.hamzah.blaze.util.Storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class DecompressionUiState(
    val active: Boolean = false,
    val currentTitle: String? = null,
    val fileProgress: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    val total: Int = 0
) {
    val processed: Int get() = completed + failed

    val overallProgress: Int
        get() {
            if (total <= 0) return 0
            val finished = processed.coerceAtMost(total)
            val current = if (finished < total) fileProgress / 100f else 0f
            return (((finished + current) / total) * 100f).roundToInt().coerceIn(0, 100)
        }
}

data class DecompressionSummary(
    val total: Int,
    val completed: Int,
    val failed: Int
)

object DecompressionQueue {
    private const val PREFS = "blaze_decompression"
    private const val KEY_PENDING = "pending"
    private val lock = Any()
    private val _state = MutableStateFlow(DecompressionUiState())
    val state: StateFlow<DecompressionUiState> = _state.asStateFlow()

    fun pendingPaths(context: Context): List<String> = synchronized(lock) {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PENDING, null) ?: return emptyList()
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val path = array.optString(i)
                    if (path.isNotBlank()) add(path)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun enqueue(context: Context, paths: List<String>): Int = synchronized(lock) {
        val existing = pendingPaths(context).toMutableList()
        var added = 0
        for (path in paths) {
            if (path.isNotBlank() && path !in existing && File(path).isFile) {
                existing += path
                added++
            }
        }
        if (added > 0) {
            savePending(context, existing)
            _state.value = DecompressionUiState(active = true, total = existing.size)
            DecompressionScheduler.enqueue(context)
        }
        added
    }

    internal fun removePending(context: Context, path: String) = synchronized(lock) {
        val current = pendingPaths(context)
        if (path in current) savePending(context, current.filterNot { it == path })
    }

    internal fun updateState(transform: (DecompressionUiState) -> DecompressionUiState) {
        _state.value = transform(_state.value)
    }

    internal fun updateFileProgress(progress: Int): DecompressionUiState {
        val next = _state.value.copy(fileProgress = progress.coerceIn(0, 100))
        _state.value = next
        return next
    }

    internal fun finishRun(summary: DecompressionSummary?) {
        _state.value = if (summary != null && (summary.completed > 0 || summary.failed > 0)) {
            DecompressionUiState(
                active = false,
                completed = summary.completed,
                failed = summary.failed,
                total = summary.total
            )
        } else {
            DecompressionUiState()
        }
    }

    fun cancel(context: Context) {
        synchronized(lock) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PENDING)
                .commit()
        }
        DecompressionScheduler.cancel(context)
        finishRun(null)
    }

    private fun savePending(context: Context, paths: List<String>) {
        val array = JSONArray()
        paths.forEach { array.put(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING, array.toString())
            .commit()
    }
}

object DecompressionScheduler {
    private const val WORK_NAME = "blaze-decompress-queue"

    fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<DecompressionWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

class DecompressionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo =
        Notifications.compressionForeground(
            context = applicationContext,
            title = "Making videos compatible",
            text = "Preparing…",
            progress = 0,
            indeterminate = true
        )

    override suspend fun doWork(): Result {
        val context = applicationContext
        Notifications.createChannels(context)
        if (!Storage.hasAccess(context)) {
            DecompressionQueue.finishRun(null)
            return Result.success()
        }
        val initial = DecompressionQueue.pendingPaths(context)
        if (initial.isEmpty()) {
            DecompressionQueue.finishRun(null)
            return Result.success()
        }
        var completed = 0
        var failed = 0
        var total = initial.size
        var started = false
        DecompressionQueue.updateState {
            DecompressionUiState(active = true, total = total)
        }
        try {
            while (!isStopped) {
                val pending = DecompressionQueue.pendingPaths(context)
                if (pending.isEmpty()) break
                val processed = completed + failed
                total = processed + pending.size
                val position = (processed + 1).coerceAtMost(total)
                val path = pending.first()
                val file = File(path)
                if (!file.isFile) {
                    DecompressionQueue.removePending(context, path)
                    continue
                }
                file.parentFile?.let { VideoCompressor.recoverFolder(it) }
                val title = displayTitle(file)
                DecompressionQueue.updateState {
                    it.copy(
                        active = true,
                        currentTitle = title,
                        fileProgress = 0,
                        completed = completed,
                        failed = failed,
                        total = total
                    )
                }
                if (!started) {
                    setForeground(
                        Notifications.compressionForeground(
                            context = context,
                            title = "Making videos compatible",
                            text = "$position of $total • $title",
                            progress = DecompressionQueue.state.value.overallProgress,
                            indeterminate = false
                        )
                    )
                    started = true
                } else {
                    Notifications.updateCompressionProgress(
                        context,
                        "Making videos compatible",
                        "$position of $total • $title",
                        DecompressionQueue.state.value.overallProgress,
                        false
                    )
                }
                DecompressionQueue.updateFileProgress(15)
                val ok = Decompressor.makeCompatible(context, file)
                if (ok) {
                    completed++
                } else {
                    failed++
                    Log.w(TAG, "Could not decompress ${file.name}")
                }
                DecompressionQueue.removePending(context, path)
                DecompressionQueue.updateState {
                    it.copy(
                        completed = completed,
                        failed = failed,
                        fileProgress = 0,
                        total = total
                    )
                }
            }
            DecompressionQueue.finishRun(
                DecompressionSummary(total = total, completed = completed, failed = failed)
            )
            if (!isStopped && (completed > 0 || failed > 0)) {
                val summary = buildString {
                    if (completed > 0) {
                        append("$completed video${if (completed == 1) "" else "s"} ready for other apps")
                    }
                    if (failed > 0) {
                        if (isNotEmpty()) append(" • ")
                        append("$failed could not be changed")
                    }
                }
                Notifications.compatibilityFinished(context, summary)
            }
            return Result.success()
        } catch (cancel: CancellationException) {
            DecompressionQueue.finishRun(null)
            throw cancel
        } catch (error: Throwable) {
            Log.e(TAG, "Decompression queue failed", error)
            DecompressionQueue.finishRun(null)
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
