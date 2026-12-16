package com.hamzah.blaze.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {
    @Test
    fun parsesAndComparesVersions() {
        assertTrue(UpdateVersions.isNewer("1.4.0", "1.3.2"))
        assertTrue(UpdateVersions.isNewer("v1.10.0", "1.9.9"))
        assertTrue(UpdateVersions.isNewer("2.0", "1.9.9"))
        assertFalse(UpdateVersions.isNewer("1.3.2", "1.3.2"))
        assertFalse(UpdateVersions.isNewer("1.3.1", "1.3.2"))
        assertFalse(UpdateVersions.isNewer("v1.3.2", "1.3.2"))
    }

    @Test
    fun parsesAllComponentsSafely() {
        assertEquals(listOf(1, 3, 2), UpdateVersions.parse("v1.3.2"))
        assertEquals(listOf(1, 4, 0), UpdateVersions.parse("1.4.0-beta"))
        assertEquals(listOf(1, 0, 0), UpdateVersions.parse("1.x.0"))
    }

    @Test
    fun formatsReleaseNotes() {
        val raw = """
            # Blaze 1.4.0
            - **Ambient mode** rebuilt
            * Rounded icons
            Keep `this` text
            SHA256: abcdef
            0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
        """.trimIndent()
        assertEquals(
            "Blaze 1.4.0\n• Ambient mode rebuilt\n• Rounded icons\nKeep this text",
            UpdateNotes.format(raw)
        )
    }
}
