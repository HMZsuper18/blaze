package com.hamzah.blaze.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressionPlannerTest {
    private fun info(
        width: Int,
        height: Int,
        durationMs: Long,
        bitrate: Int,
        mime: String = "video/avc"
    ) = VideoTrackInfo(
        mime = mime,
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

        val hd = CompressionPlanner.plan(info(1280, 720, 60_000, 2_000_000), 15_000_000)
        assertFalse(hd.scaleToShortSide)
    }

    @Test
    fun keepsSmallerResolution() {
        val plan = CompressionPlanner.plan(info(640, 480, 30_000, 1_800_000), 6_000_000)
        assertFalse(plan.scaleToShortSide)
        assertEquals(756_000, plan.videoBitrate)
    }

    @Test
    fun adaptsBitrateDownForAlreadyEfficientVideo() {
        val plan = CompressionPlanner.plan(info(1280, 720, 60_000, 1_000_000), 7_500_000)
        assertEquals(420_000, plan.videoBitrate)
        assertEquals(CompressionPlanner.AUDIO_BITRATE, plan.audioBitrate)
    }

    @Test
    fun neverDropsBelowMinimumBitrate() {
        val plan = CompressionPlanner.plan(info(320, 240, 60_000, 150_000), 1_000_000)
        assertTrue(plan.videoBitrate >= CompressionPlanner.MIN_VIDEO_BITRATE)
    }

    @Test
    fun skipsAlreadyEfficientVideosWithoutEncoding() {
        // 720p clip at about 120 kbps video + 128 kbps audio.
        val efficient = info(1280, 720, 451_000, 120_000)
        assertFalse(CompressionPlanner.shouldAttempt(efficient, 14_529_019L))

        val tiny480 = info(854, 480, 1_171_000, 173_000)
        assertFalse(CompressionPlanner.shouldAttempt(tiny480, 45_387_430L))
    }

    @Test
    fun attemptsCompressionWhenSavingsAreLikely() {
        val hd = info(1280, 720, 1_194_000, 697_000)
        assertTrue(CompressionPlanner.shouldAttempt(hd, 124_333_573L))

        val long480 = info(854, 480, 3_401_000, 636_000)
        assertTrue(CompressionPlanner.shouldAttempt(long480, 328_551_171L))
    }

    @Test
    fun attemptsCompressionWhenMetadataIsMissing() {
        assertTrue(CompressionPlanner.shouldAttempt(info(1280, 720, 0, 0), 10_000_000L))
        assertTrue(CompressionPlanner.shouldAttempt(info(1280, 720, 60_000, 0), 10_000_000L))
    }
}
