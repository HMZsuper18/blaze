package com.hamzah.blaze.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoQualityTest {
    @Test
    fun portraitStreamsUseShortSideForQualityLevel() {
        assertEquals(720, VideoQuality.levelFor(720, 1280))
        assertEquals(1080, VideoQuality.levelFor(1080, 1920))
        assertEquals(720, VideoQuality.levelFor(1280, 720))
        assertEquals(1080, VideoQuality.levelFor(1920, 1080))
        assertEquals(640, VideoQuality.levelFor(0, 640))
    }

    @Test
    fun defaultQualityHandlesMissing720AndShorts() {
        assertEquals(720, VideoQuality.defaultQuality(listOf(1920, 720, 360)))
        assertEquals(720, VideoQuality.defaultQuality(listOf(1080, 720, 480)))
        assertEquals(480, VideoQuality.defaultQuality(listOf(1080, 480)))
        assertEquals(1080, VideoQuality.defaultQuality(listOf(1080)))
    }

    @Test
    fun resolveQualityNeverLeavesQualityUnavailable() {
        assertEquals(720, VideoQuality.resolveQuality(720, listOf(1280, 720, 360)))
        assertEquals(480, VideoQuality.resolveQuality(720, listOf(1080, 480)))
        assertEquals(1080, VideoQuality.resolveQuality(720, listOf(1080)))
        assertEquals(360, VideoQuality.resolveQuality(360, listOf(1280, 360)))
        assertEquals(null, VideoQuality.defaultQuality(emptyList()))
    }

    @Test
    fun selectableHeightsKeepsSelectedLevelVisible() {
        assertEquals(listOf(1080), VideoQuality.selectableHeights(listOf(2160, 1080), 1080))
        assertTrue(1440 in VideoQuality.selectableHeights(listOf(2160, 1440), 1440))
    }

    @Test
    fun formatSelectorSupportsPortraitAndFallsBack() {
        val selector = VideoQuality.formatSelector(720)
        assertTrue("height<=$selector".contains("height<=720"))
        assertTrue(selector.contains("width<=720][height>720"))
        assertTrue(selector.endsWith("/b"))
        assertTrue(VideoQuality.matchesCap(720, 1280, 720))
        assertTrue(VideoQuality.matchesCap(1280, 720, 720))
        assertTrue(!VideoQuality.matchesCap(1080, 1920, 720))
    }

    @Test
    fun mediaProbeParserNormalizesPortraitHeights() {
        val json = """
            {
              "title": "Short",
              "duration": 20,
              "formats": [
                {"format_id":"1","vcodec":"avc1","acodec":"none","width":1080,"height":1920},
                {"format_id":"2","vcodec":"avc1","acodec":"none","width":720,"height":1280},
                {"format_id":"3","vcodec":"avc1","acodec":"mp4a","width":360,"height":640},
                {"format_id":"4","vcodec":"none","acodec":"mp4a","abr":128}
              ]
            }
        """.trimIndent()
        val probe = MediaProbeParser.parse(json)
        assertEquals(listOf(1080, 720, 360), probe.videoHeights)
        assertEquals(720, VideoQuality.defaultQuality(probe.videoHeights))
    }
}
