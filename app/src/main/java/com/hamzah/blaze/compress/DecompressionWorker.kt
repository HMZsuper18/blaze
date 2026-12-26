package com.hamzah.blaze.compress

import android.app.ActivityManager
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
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tf
import com.hamzah.blaze.util.Storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
        if (existing.isNotEmpty()) {
            savePending(context, existing)
            if (added > 0 || !_state.value.active) {
                _state.value = DecompressionUiState(active = true, total = existing.size)
            }
            DecompressionScheduler.enqueue(context)
        }
        added
    }

    fun resume(context: Context): Boolean {
        val pending = pendingPaths(context)
        if (pending.isEmpty()) return false
        synchronized(lock) {
            if (!_state.value.active) {
                _state.value = DecompressionUiState(active = true, total = pending.size)
            }
        }
        DecompressionScheduler.enqueue(context)
        return true
    }

    internal fun removePending(context: Context, path: String) = synchronized(lock) {
        val current = pendingPaths(context)
        if (path in current) savePending(context, current.filterNot { it == path })
    }

    internal fun updateState(transform: (DecompressionUiState) -> DecompressionUiState) {
        synchronized(lock) {
            _state.value = transform(_state.value)
        }
    }

    internal fun updateFileProgress(progress: Int): DecompressionUiState {
        return synchronized(lock) {
            val next = _state.value.copy(fileProgress = progress.coerceIn(0, 100))
            _state.value = next
            next
        }
    }

    internal fun finishRun(summary: DecompressionSummary?) {
        synchronized(lock) {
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
            title = t(applicationContext, "Making videos compatible"),
            text = t(applicationContext, "Preparing…"),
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
        var total = initial.size
        val concurrency = chooseConcurrency(context, total)
        val completed = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val inFlight = mutableSetOf<String>()
        val queueLock = Any()
        val notifyLock = Any()
        DecompressionQueue.updateState {
            DecompressionUiState(active = true, total = total)
        }
        try {
            setForeground(
                Notifications.compressionForeground(
                    context = context,
                    title = t(context, "Making videos compatible"),
                    text = if (total == 1) t(context, "Preparing…") else tf(context, "Preparing %d videos…", total),
                    progress = 0,
                    indeterminate = false
                )
            )
            coroutineScope {
                List(concurrency) {
                    launch(Dispatchers.IO) {
                        while (isActive && !isStopped) {
                            val path = synchronized(queueLock) {
                                val next = DecompressionQueue.pendingPaths(context)
                                    .firstOrNull { it !in inFlight }
                                if (next != null) inFlight += next
                                next
                            } ?: break
                            try {
                            val file = File(path)
                            if (!file.isFile) {
                                DecompressionQueue.removePending(context, path)
                                continue
                            }
                            file.parentFile?.let { VideoCompressor.recoverFolder(it) }
                            val title = displayTitle(file)
                            val doneNow = completed.get() + failed.get()
                            val position = (doneNow + 1).coerceAtMost(total)
                            DecompressionQueue.updateState {
                                it.copy(
                                    active = true,
                                    currentTitle = title,
                                    fileProgress = 15,
                                    completed = completed.get(),
                                    failed = failed.get(),
                                    total = total
                                )
                            }
                            synchronized(notifyLock) {
                                Notifications.updateCompressionProgress(
                                    context,
                                    t(context, "Making videos compatible"),
                                    tf(context, "%d of %d • %s", position, total, title),
                                    DecompressionQueue.state.value.overallProgress,
                                    false
                                )
                            }
                            val ok = runCatching { Decompressor.makeCompatible(context, file) }
                                .getOrElse { e ->
                                    if (e is CancellationException) throw e
                                    Log.w(TAG, "Decompression failed for ${file.name}", e)
                                    false
                                }
                            if (ok) completed.incrementAndGet() else failed.incrementAndGet()
                            DecompressionQueue.removePending(context, path)
                            val pendingCount = DecompressionQueue.pendingPaths(context).size
                            val currentTotal = (completed.get() + failed.get() + pendingCount)
                                .coerceAtLeast(total)
                            total = currentTotal
                            DecompressionQueue.updateState {
                                it.copy(
                                    active = true,
                                    completed = completed.get(),
                                    failed = failed.get(),
                                    fileProgress = 0,
                                    total = currentTotal
                                )
                            }
                            } finally {
                                synchronized(queueLock) { inFlight.remove(path) }
                            }
                        }
                    }
                }.forEach { it.join() }
            }
            val done = completed.get()
            val bad = failed.get()
            DecompressionQueue.finishRun(
                DecompressionSummary(total = total, completed = done, failed = bad)
            )
            if (!isStopped && (done > 0 || bad > 0)) {
                val summary = buildList {
                    if (done > 0) {
                        add(
                            if (done == 1) {
                                tf(context, "%d video ready for other apps", done)
                            } else {
                                tf(context, "%d videos ready for other apps", done)
                            }
                        )
                    }
                    if (bad > 0) add(tf(context, "%d could not be changed", bad))
                }.joinToString(" • ")
                Notifications.compatibilityFinished(context, summary)
            }
            return Result.success()
        } catch (cancel: CancellationException) {
            DecompressionQueue.finishRun(null)
            throw cancel
        } catch (error: Throwable) {
            Log.e(TAG, "Decompression queue failed", error)
            val hasPending = DecompressionQueue.pendingPaths(context).isNotEmpty()
            if (hasPending && !isStopped) {
                DecompressionQueue.resume(context)
            } else {
                DecompressionQueue.finishRun(null)
            }
            return Result.success()
        } finally {
            Notifications.cancelCompressionProgress(context)
        }
    }

    private fun chooseConcurrency(context: Context, total: Int): Int {
        if (total <= 1) return 1
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (activityManager?.isLowRamDevice == true) return 1
        val memoryClass = activityManager?.memoryClass ?: 128
        val cores = Runtime.getRuntime().availableProcessors()
        if (memoryClass < 128 || cores < 4) return 1
        val wanted = when {
            cores >= 6 && memoryClass >= 192 -> 3
            else -> 2
        }
        return wanted.coerceAtMost(total)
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
