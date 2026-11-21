package com.hamzah.blaze.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProgressTest {
    @Test
    fun resumesAfterOneMinuteAndBeforeLastMinute() {
        val progress = PlaybackProgress(
            positionMs = 90_000L,
            durationMs = 240_000L,
            updatedAt = 0L
        )
        assertTrue(progress.isResumable)
        assertEquals(90_000L, progress.resumePositionMs)
    }

    @Test
    fun doesNotResumeBeforeCheckpoint() {
        val progress = PlaybackProgress(
            positionMs = 45_000L,
            durationMs = 240_000L,
            updatedAt = 0L
        )
        assertFalse(progress.isResumable)
        assertEquals(0L, progress.resumePositionMs)
    }

    @Test
    fun doesNotResumeInsideLastMinute() {
        val progress = PlaybackProgress(
            positionMs = 200_000L,
            durationMs = 240_000L,
            updatedAt = 0L
        )
        assertFalse(progress.isResumable)
        assertEquals(0L, progress.resumePositionMs)
    }

    @Test
    fun fractionIsClamped() {
        val progress = PlaybackProgress(
            positionMs = 300_000L,
            durationMs = 240_000L,
            updatedAt = 0L
        )
        assertEquals(1f, progress.fraction, 0.0001f)
    }
}
