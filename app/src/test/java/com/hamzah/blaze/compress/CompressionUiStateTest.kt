package com.hamzah.blaze.compress

import org.junit.Assert.assertEquals
import org.junit.Test

class CompressionUiStateTest {
    @Test
    fun skippedFilesCountAsProcessedProgress() {
        val state = CompressionUiState(
            active = true,
            currentTitle = "clip",
            fileProgress = 50,
            completed = 1,
            skipped = 2,
            failed = 0,
            total = 5
        )
        assertEquals(3, state.processed)
        assertEquals(70, state.overallProgress)
    }

    @Test
    fun progressStaysWithinBounds() {
        val done = CompressionUiState(
            active = false,
            completed = 4,
            skipped = 1,
            failed = 1,
            total = 5,
            fileProgress = 100
        )
        assertEquals(100, done.overallProgress)
        assertEquals(0, CompressionUiState().overallProgress)
    }
}
