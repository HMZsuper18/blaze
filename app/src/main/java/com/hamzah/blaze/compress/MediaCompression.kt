package com.hamzah.blaze.compress

import android.content.Context
import com.hamzah.blaze.data.DownloadedMedia
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import kotlin.math.roundToInt

data class CompressionUiState(
    val active: Boolean = false,
    val currentTitle: String? = null,
    val fileProgress: Int = 0,
    val completed: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val total: Int = 0,
    val savedBytes: Long = 0L
) {
    val processed: Int
        get() = completed + skipped + failed

    val overallProgress: Int
        get() {
            if (total <= 0) return 0
            val finished = processed.coerceAtMost(total)
            val current = if (finished < total) fileProgress / 100f else 0f
            return (((finished + current) / total) * 100f).roundToInt().coerceIn(0, 100)
        }
}

data class CompressionQueueSummary(
    val total: Int,
    val compressed: Int,
    val skipped: Int,
    val failed: Int,
    val savedBytes: Long
)

object MediaCompression {
    private const val PREFS = "blaze_compression"
    private const val KEY_PENDING = "pending"
    private const val KEY_SKIPPED = "skipped"
    private const val MAX_SKIPPED = 500
    private val lock = Any()

    private val _state = MutableStateFlow(CompressionUiState())
    val state: StateFlow<CompressionUiState> = _state.asStateFlow()

    fun pendingPaths(context: Context): List<String> = synchronized(lock) {
        loadPending(context)
    }

    fun hasPending(context: Context): Boolean = pendingPaths(context).isNotEmpty()

    fun needsCompression(context: Context, file: File): Boolean {
        if (!VideoProbe.isVideoFile(file)) return false
        if (!VideoCompressor.isHevcEncoderAvailable()) return false
        val info = VideoProbe.videoInfo(file) ?: return false
        if (info.isHevc) return false
        if (!CompressionPlanner.shouldAttempt(info, file.length())) return false
        if (isSkipped(context, file)) return false
        return true
    }

    fun uncompressedPaths(context: Context, items: List<DownloadedMedia>): List<String> {
        return items.asSequence()
            .filter { it.mediaType == com.hamzah.blaze.data.MediaType.VIDEO }
            .map { it.mainFile }
            .filter { needsCompression(context, it) }
            .map { it.absolutePath }
            .distinct()
            .toList()
    }

    fun enqueueAuto(context: Context, file: File): Boolean {
        if (!needsCompression(context, file)) return false
        addPending(context, listOf(file.absolutePath))
        CompressionScheduler.enqueue(context)
        return true
    }

    fun enqueueAll(context: Context, paths: List<String>): Int {
        val eligible = paths.filter { needsCompression(context, File(it)) }
        if (eligible.isEmpty()) return 0
        val added = addPending(context, eligible)
        CompressionScheduler.enqueue(context)
        return added
    }

    internal fun addPending(context: Context, paths: List<String>): Int = synchronized(lock) {
        val current = loadPending(context).toMutableList()
        var added = 0
        for (path in paths) {
            if (path.isNotBlank() && path !in current) {
                current += path
                added++
            }
        }
        if (added > 0) savePending(context, current)
        added
    }

    internal fun removePending(context: Context, path: String) = synchronized(lock) {
        val current = loadPending(context)
        if (path in current) savePending(context, current.filterNot { it == path })
    }

    internal fun clearPending(context: Context) = synchronized(lock) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING)
            .commit()
    }

    fun cancel(context: Context) {
        clearPending(context)
        CompressionScheduler.cancel(context)
        finishRun(null)
    }

    private fun isSkipped(context: Context, file: File): Boolean = synchronized(lock) {
        val key = skipKey(file)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_SKIPPED, emptySet())
            .orEmpty()
            .contains(key)
    }

    internal fun markSkipped(context: Context, file: File) = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keys = prefs.getStringSet(KEY_SKIPPED, emptySet())
            .orEmpty()
            .toMutableSet()
        if (keys.size >= MAX_SKIPPED) {
            keys.remove(keys.firstOrNull())
        }
        keys += skipKey(file)
        prefs.edit().putStringSet(KEY_SKIPPED, keys).apply()
    }

    private fun skipKey(file: File): String =
        "${file.absolutePath}|${file.length()}|${file.lastModified()}"

    private fun loadPending(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PENDING, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val path = array.optString(index)
                    if (path.isNotBlank()) add(path)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun savePending(context: Context, paths: List<String>) {
        val array = JSONArray()
        paths.forEach { array.put(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING, array.toString())
            .commit()
    }

    internal fun updateState(transform: (CompressionUiState) -> CompressionUiState) {
        _state.value = transform(_state.value)
    }

    internal fun updateFileProgress(progress: Int): CompressionUiState {
        val next = _state.value.copy(fileProgress = progress.coerceIn(0, 100))
        _state.value = next
        return next
    }

    internal fun finishRun(summary: CompressionQueueSummary?) {
        _state.value = if (summary != null && (summary.compressed > 0 || summary.skipped > 0 || summary.failed > 0)) {
            CompressionUiState(
                active = false,
                completed = summary.compressed,
                skipped = summary.skipped,
                failed = summary.failed,
                total = summary.total,
                savedBytes = summary.savedBytes
            )
        } else {
            CompressionUiState()
        }
    }
}
