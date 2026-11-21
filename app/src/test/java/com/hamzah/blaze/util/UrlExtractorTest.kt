package com.hamzah.blaze.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrlExtractorTest {
    @Test
    fun extractsYoutubeFromShareText() {
        val link = UrlExtractor.extract(
            "Rick Astley - Never Gonna Give You Up\nhttps://youtu.be/dQw4w9WgXcQ?si=abc123"
        )
        assertEquals(Platform.YOUTUBE, link?.platform)
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=abc123", link?.url)
    }

    @Test
    fun extractsYoutubeShorts() {
        val link = UrlExtractor.extract("https://www.youtube.com/shorts/abcDEF12345")
        assertEquals(Platform.YOUTUBE, link?.platform)
    }

    @Test
    fun trimsTrailingPunctuation() {
        val link = UrlExtractor.extract("Watch this: https://youtu.be/dQw4w9WgXcQ).")
        assertEquals("https://youtu.be/dQw4w9WgXcQ", link?.url)
    }

    @Test
    fun extractsTikTok() {
        val link = UrlExtractor.extract("https://www.tiktok.com/@user/video/1234567890")
        assertEquals(Platform.TIKTOK, link?.platform)
    }

    @Test
    fun extractsInstagram() {
        val link = UrlExtractor.extract("https://www.instagram.com/reel/Cabcdef123/")
        assertEquals(Platform.INSTAGRAM, link?.platform)
    }

    @Test
    fun rejectsUnsupportedHosts() {
        assertNull(UrlExtractor.extract("https://example.com/video/1"))
        assertNull(UrlExtractor.extract("no link here"))
        assertNull(UrlExtractor.extract(null))
    }
}
