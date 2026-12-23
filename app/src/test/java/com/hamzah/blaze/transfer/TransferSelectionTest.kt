package com.hamzah.blaze.transfer

import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.util.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TransferSelectionTest {
    @Test
    fun videoCarriesCaptionThumbnailMetadataAndExtraFiles() {
        val base = Files.createTempDirectory("blaze-selection-video").toFile()
        try {
            val folder = File(base, "Lesson 1").apply { mkdirs() }
            val main = File(folder, "video.mp4").apply { writeBytes(patternBytes(128)) }
            val caption = File(folder, "captions.srt").apply { writeText("1\n00:00:00,000 --> 00:00:01,000\nHello\n") }
            File(folder, "captions.vtt").writeText("WEBVTT\n")
            File(folder, "metadata.json").writeText("""{"title":"Lesson 1","url":"https://example.com/watch"}""")
            File(folder, "worksheet.txt").writeText("extra attachment")
            val thumbnail = File(base, "hashed-thumb.jpg").apply { writeBytes(patternBytes(64)) }
            val item = media(
                folder = folder,
                title = "Lesson 1",
                main = main,
                captions = caption,
                type = MediaType.VIDEO,
                thumbnail = thumbnail,
                platform = Platform.YOUTUBE
            )

            val sources = TransferSelection.buildSources(listOf(item))
            val specs = sources.map { it.spec }
            assertEquals(6, sources.size)
            assertEquals(1, TransferProtocol.mediaCount(specs))
            assertNull(TransferProtocol.validateFiles(specs))

            val groupIds = specs.map { it.groupId }.toSet()
            assertEquals(1, groupIds.size)
            assertTrue(groupIds.single().isNotBlank())
            assertTrue(specs.all { it.groupName == "Lesson 1" })

            val byName = specs.associateBy { it.name }
            assertEquals(TransferFileRole.MAIN, byName.getValue("video.mp4").role)
            assertEquals(TransferFileRole.CAPTION, byName.getValue("captions.srt").role)
            assertEquals(TransferFileRole.CAPTION, byName.getValue("captions.vtt").role)
            assertEquals(TransferFileRole.THUMBNAIL, byName.getValue("thumbnail.jpg").role)
            assertEquals(TransferFileRole.METADATA, byName.getValue("metadata.json").role)
            assertEquals(TransferFileRole.ATTACHMENT, byName.getValue("worksheet.txt").role)
            val thumbSource = sources.first { it.spec.name == "thumbnail.jpg" }
            assertEquals(thumbnail.canonicalPath, thumbSource.file.canonicalPath)
            assertEquals("application/x-subrip", byName.getValue("captions.srt").mime)
            assertEquals("text/vtt", byName.getValue("captions.vtt").mime)
            assertEquals("image/jpeg", byName.getValue("thumbnail.jpg").mime)
            assertEquals("application/json", byName.getValue("metadata.json").mime)
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun snapTubeAudioGetsCanonicalCaptionAndThumbnailNames() {
        val base = Files.createTempDirectory("blaze-selection-audio").toFile()
        try {
            val index = File(base, "snaptube-index/abc").apply { mkdirs() }
            val main = File(base, "source/My Song.mp3").apply {
                parentFile?.mkdirs()
                writeBytes(patternBytes(96))
            }
            val caption = File(base, "source/My Song_ar.srt").apply {
                writeText("1\n00:00:00,000 --> 00:00:01,000\nمرحبا\n")
            }
            val thumbnail = File(base, "cached-art.webp").apply { writeBytes(patternBytes(48)) }
            File(index, "metadata.json").writeText("""{"watchedMs":1000,"durationMs":5000}""")
            val item = media(
                folder = index,
                title = "My Song",
                main = main,
                captions = caption,
                type = MediaType.AUDIO,
                thumbnail = thumbnail,
                platform = Platform.SNAPTUBE,
                directSource = true
            )

            val sources = TransferSelection.buildSources(listOf(item))
            val specs = sources.map { it.spec }
            assertEquals(1, TransferProtocol.mediaCount(specs))
            assertNull(TransferProtocol.validateFiles(specs))
            assertTrue(specs.all { it.groupName == "My Song" })
            val byName = specs.associateBy { it.name }
            assertEquals(TransferFileRole.MAIN, byName.getValue("My Song.mp3").role)
            assertEquals(TransferFileRole.CAPTION, byName.getValue("captions.srt").role)
            assertEquals(TransferFileRole.THUMBNAIL, byName.getValue("thumbnail.webp").role)
            assertEquals(TransferFileRole.METADATA, byName.getValue("metadata.json").role)
            assertEquals("audio/mpeg", byName.getValue("My Song.mp3").mime)
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun photoAlbumStaysTogetherWithEveryImageAndMetadata() {
        val base = Files.createTempDirectory("blaze-selection-album").toFile()
        try {
            val folder = File(base, "Trip").apply { mkdirs() }
            val first = File(folder, "first.jpg").apply { writeBytes(patternBytes(64)) }
            val second = File(folder, "second.jpg").apply { writeBytes(patternBytes(96)) }
            val third = File(folder, "third.png").apply { writeBytes(patternBytes(128)) }
            File(folder, "metadata.json").writeText("""{"title":"Trip"}""")
            val item = media(
                folder = folder,
                title = "Trip",
                main = third,
                captions = null,
                type = MediaType.IMAGE,
                thumbnail = third,
                platform = Platform.INSTAGRAM,
                imageCount = 3
            )

            val sources = TransferSelection.buildSources(listOf(item))
            val specs = sources.map { it.spec }
            assertEquals(1, TransferProtocol.mediaCount(specs))
            assertNull(TransferProtocol.validateFiles(specs))
            assertTrue(specs.all { it.groupId == specs.first().groupId })
            assertTrue(specs.all { it.groupName == "Trip" })
            assertEquals(listOf("third.png"), specs.filter { it.role == TransferFileRole.MAIN }.map { it.name })
            assertEquals(
                setOf("first.jpg", "second.jpg"),
                specs.filter { it.role == TransferFileRole.ATTACHMENT }.map { it.name }.toSet()
            )
            assertEquals(TransferFileRole.METADATA, specs.first { it.name == "metadata.json" }.role)
            assertTrue(specs.none { it.name.startsWith("thumbnail") })
            assertEquals(first.length() + second.length() + third.length(), specs.filter { it.role != TransferFileRole.METADATA }.sumOf { it.size })
            assertEquals(4, sources.size)
            assertNotNull(sources.firstOrNull { it.spec.name == "first.jpg" })
        } finally {
            base.deleteRecursively()
        }
    }

    private fun media(
        folder: File,
        title: String,
        main: File,
        captions: File?,
        type: MediaType,
        thumbnail: File?,
        platform: Platform,
        directSource: Boolean = false,
        imageCount: Int = 0
    ): DownloadedMedia = DownloadedMedia(
        folder = folder,
        platform = platform,
        title = title,
        mainFile = main,
        captionsFile = captions,
        mediaType = type,
        size = main.length(),
        lastModified = main.lastModified(),
        thumbnailUrl = null,
        thumbnailFile = thumbnail,
        sourceUrl = null,
        directSource = directSource,
        imageCount = imageCount
    )

    private fun patternBytes(size: Int): ByteArray =
        ByteArray(size) { index -> ((index * 31 + (index ushr 8) * 7) and 0xFF).toByte() }
}
