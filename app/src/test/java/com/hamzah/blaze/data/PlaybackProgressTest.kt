package com.hamzah.blaze.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProgressTest {
    @Test
    fun resumesAfterOneMinuteAndBeforeLastNinetySeconds() {
        val progress = PlaybackProgress(
            positionMs = 90_000L,
            durationMs = 300_000L,
            updatedAt = 0L
        )
        assertTrue(progress.isResumable)
        assertFalse(progress.isFinished)
        assertEquals(90_000L, progress.resumePositionMs)
    }

    @Test
    fun doesNotResumeBeforeCheckpoint() {
        val progress = PlaybackProgress(
            positionMs = 45_000L,
            durationMs = 300_000L,
            updatedAt = 0L
        )
        assertFalse(progress.isResumable)
        assertEquals(0L, progress.resumePositionMs)
    }

    @Test
    fun insideLastNinetySecondsCountsAsFinished() {
        val progress = PlaybackProgress(
            positionMs = 215_000L,
            durationMs = 300_000L,
            updatedAt = 0L
        )
        assertTrue(progress.isFinished)
        assertFalse(progress.isResumable)
        assertEquals(0L, progress.resumePositionMs)
        assertEquals(1f, progress.fraction, 0.0001f)
    }

    @Test
    fun justBeforeEndMarginIsStillResumable() {
        val progress = PlaybackProgress(
            positionMs = 209_000L,
            durationMs = 300_000L,
            updatedAt = 0L
        )
        assertFalse(progress.isFinished)
        assertTrue(progress.isResumable)
        assertEquals(209_000L, progress.resumePositionMs)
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
