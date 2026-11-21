package com.hamzah.blaze.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SubtitleParserTest {
    @Test
    fun removesOverlappingCues() {
        val file = Files.createTempFile("captions", ".srt").toFile()
        try {
            file.writeText(
                """
                1
                00:00:01,000 --> 00:00:04,000
                First line

                2
                00:00:02,000 --> 00:00:05,000
                Second line

                3
                00:00:06,000 --> 00:00:08,000
                Third line
                """.trimIndent()
            )
            val cues = SubtitleParser.parse(file)
            assertEquals(3, cues.size)
            assertTrue(cues[0].endMs <= cues[1].startMs)
            assertTrue(cues[1].endMs <= cues[2].startMs)
        } finally {
            file.delete()
        }
    }

    @Test
    fun mergesConsecutiveDuplicateText() {
        val file = Files.createTempFile("captions", ".srt").toFile()
        try {
            file.writeText(
                """
                1
                00:00:01,000 --> 00:00:02,000
                Same line

                2
                00:00:02,000 --> 00:00:03,000
                Same line

                3
                00:00:04,000 --> 00:00:05,000
                Other
                """.trimIndent()
            )
            val cues = SubtitleParser.parse(file)
            assertEquals(2, cues.size)
            assertEquals("Same line", cues[0].text)
            assertEquals(3000L, cues[0].endMs)
        } finally {
            file.delete()
        }
    }

    @Test
    fun stripsTagsAndSupportsVttTimestamps() {
        val file = Files.createTempFile("captions", ".vtt").toFile()
        try {
            file.writeText(
                """
                WEBVTT

                00:00:01.000 --> 00:00:03.000
                <c>Hello</c> &amp; welcome
                """.trimIndent()
            )
            val cues = SubtitleParser.parse(file)
            assertEquals(1, cues.size)
            assertEquals("Hello & welcome", cues[0].text)
        } finally {
            file.delete()
        }
    }
}
