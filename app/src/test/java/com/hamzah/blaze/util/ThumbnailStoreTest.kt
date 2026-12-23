package com.hamzah.blaze.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ThumbnailStoreTest {
    @Test
    fun receivedFolderThumbnailIsVisibleBeforeCacheMigration() {
        val base = Files.createTempDirectory("blaze-thumb-sidecar").toFile()
        try {
            val folder = File(base, "received-video").apply { mkdirs() }
            val thumbnail = File(folder, "thumbnail.jpg").apply { writeBytes(ByteArray(128) { 7 }) }
            val found = ThumbnailStore.find(folder)
            assertNotNull(found)
            assertEquals(thumbnail.canonicalPath, found!!.canonicalPath)
        } finally {
            base.deleteRecursively()
        }
    }
}
