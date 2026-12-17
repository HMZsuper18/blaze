package com.hamzah.blaze.data

import androidx.compose.runtime.Immutable

@Immutable
data class PlaybackProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
) {
    val hasProgress: Boolean
        get() = positionMs > 0L && durationMs > 0L

    /**
     * Playback inside the final 90 seconds counts as finished, because that
     * stretch is often the outro and people leave the video there.
     */
    val isFinished: Boolean
        get() = durationMs > 0L && positionMs > 0L &&
            positionMs >= durationMs - END_MARGIN_MS

    val fraction: Float
        get() = when {
            !hasProgress -> 0f
            isFinished -> 1f
            else -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        }

    val isResumable: Boolean
        get() = !isFinished &&
            durationMs > CHECKPOINT_MS + END_MARGIN_MS &&
            positionMs >= CHECKPOINT_MS

    val resumePositionMs: Long
        get() = if (isResumable) positionMs else 0L

    companion object {
        const val CHECKPOINT_MS = 60_000L
        const val END_MARGIN_MS = 90_000L
    }
}
