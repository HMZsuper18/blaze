package com.hamzah.blaze.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressionPlannerTest {
    private fun info(width: Int, height: Int, durationMs: Long, bitrate: Int) = VideoTrackInfo(
        mime = "video/avc",
        width = width,
        height = height,
        rotationDegrees = 0,
        durationMs = durationMs,
        bitrate = bitrate
    )

    @Test
    fun scalesLandscapeAndPortraitTo720ShortSide() {
        val landscape = CompressionPlanner.plan(info(1920, 1080, 60_000, 8_000_000), 60_000_000)
        assertTrue(landscape.scaleToShortSide)
        assertEquals(1_800_000, landscape.videoBitrate)

        val portrait = CompressionPlanner.plan(info(1080, 1920, 60_000, 8_000_000), 60_000_000)
        assertTrue(portrait.scaleToShortSide)
        assertEquals(1_800_000, portrait.videoBitrate)
    }

    @Test
    fun keepsSmallerResolution() {
        val plan = CompressionPlanner.plan(info(640, 480, 30_000, 1_800_000), 6_000_000)
        assertFalse(plan.scaleToShortSide)
        assertEquals(800_000, plan.videoBitrate)
    }

    @Test
    fun adaptsBitrateDownForAlreadyEfficientVideo() {
        val plan = CompressionPlanner.plan(info(1280, 720, 60_000, 1_000_000), 7_500_000)
        assertTrue(plan.videoBitrate <= 620_000)
        assertEquals(CompressionPlanner.AUDIO_BITRATE, plan.audioBitrate)
    }

    @Test
    fun neverDropsBelowMinimumBitrate() {
        val plan = CompressionPlanner.plan(info(320, 240, 60_000, 150_000), 1_000_000)
        assertTrue(plan.videoBitrate >= 280_000)
    }
}
