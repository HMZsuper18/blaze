package com.hamzah.blaze.data

import androidx.compose.runtime.Immutable

@Immutable
data class PlaybackProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
) {
    val fraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }

    val hasProgress: Boolean
        get() = positionMs > 0L && durationMs > 0L

    val isResumable: Boolean
        get() = durationMs > CHECKPOINT_MS + END_MARGIN_MS &&
            positionMs >= CHECKPOINT_MS &&
            positionMs <= durationMs - END_MARGIN_MS

    val resumePositionMs: Long
        get() = if (isResumable) positionMs else 0L

    companion object {
        const val CHECKPOINT_MS = 60_000L
        const val END_MARGIN_MS = 60_000L
    }
}
