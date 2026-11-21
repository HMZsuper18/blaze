package com.hamzah.blaze.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileNamingTest {
    @Test
    fun keepsArabicAndRemovesIllegalChars() {
        val name = FileNaming.sanitizeTitle("أحمد أبو الرعب: الحلقة/1؟")
        assertTrue(name.contains("أحمد أبو الرعب"))
        assertTrue(!name.contains('/'))
        assertTrue(!name.contains(':'))
    }

    @Test
    fun fallsBackWhenBlank() {
        assertEquals("video", FileNaming.sanitizeTitle("   "))
        assertEquals("video", FileNaming.sanitizeTitle("///"))
    }

    @Test
    fun truncatesUtf8Safely() {
        val value = "ا".repeat(200)
        val result = FileNaming.truncateUtf8(value, 101)
        assertTrue(result.toByteArray(Charsets.UTF_8).size <= 101)
        assertTrue(result.isNotEmpty())
    }

    @Test
    fun createsUniqueFolders() {
        val root = Files.createTempDirectory("blaze-test").toFile()
        try {
            val first = FileNaming.uniqueFolder(root, Platform.YOUTUBE, "Video")
            first.mkdirs()
            val second = FileNaming.uniqueFolder(root, Platform.YOUTUBE, "Video")
            assertEquals("Video (2)", second.name)
            second.mkdirs()
            val third = FileNaming.uniqueFolder(root, Platform.YOUTUBE, "Video")
            assertEquals("Video (3)", third.name)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun platformFolderIsLowercase() {
        val root = Files.createTempDirectory("blaze-test").toFile()
        try {
            val folder = FileNaming.uniqueFolder(root, Platform.YOUTUBE, "clip")
            assertEquals("youtube", folder.parentFile?.name)
        } finally {
            root.deleteRecursively()
        }
    }
}
