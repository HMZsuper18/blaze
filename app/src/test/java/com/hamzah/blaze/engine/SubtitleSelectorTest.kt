package com.hamzah.blaze.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSelectorTest {
    @Test
    fun prefersOriginalArabicOverTranslation() {
        val choice = SubtitleSelector.choose(
            "ar",
            manual = emptySet(),
            auto = setOf("en", "ar", "ar-en")
        )
        assertEquals("ar", choice?.key)
        assertTrue(choice?.auto == true)
    }

    @Test
    fun prefersManualSubtitle() {
        val choice = SubtitleSelector.choose(
            "en",
            manual = setOf("en"),
            auto = setOf("en", "ar-en")
        )
        assertEquals("en", choice?.key)
        assertFalse(choice?.auto == true)
    }

    @Test
    fun usesTranslatedEnglishWhenOriginalIsMissing() {
        val choice = SubtitleSelector.choose(
            "en",
            manual = emptySet(),
            auto = setOf("es", "en-es")
        )
        assertEquals("en-es", choice?.key)
        assertTrue(choice?.auto == true)
    }

    @Test
    fun availabilityOnlyAdvertisesArabicAndEnglish() {
        val languages = SubtitleSelector.availableLanguages(
            manual = setOf("fr", "en-US"),
            auto = setOf("es", "ar-es")
        )
        assertEquals(listOf("ar", "en"), languages)
    }

    @Test
    fun defaultsToVideoLanguageThenEnglish() {
        assertEquals("ar", SubtitleSelector.defaultLanguage("ar", listOf("ar", "en")))
        assertEquals("en", SubtitleSelector.defaultLanguage("en", listOf("ar", "en")))
        assertEquals("en", SubtitleSelector.defaultLanguage("es", listOf("ar", "en")))
        assertEquals("ar", SubtitleSelector.defaultLanguage("es", listOf("ar")))
        assertNull(SubtitleSelector.defaultLanguage("es", emptyList()))
    }

    @Test
    fun returnsNullWhenNoSupportedLanguageExists() {
        assertNull(SubtitleSelector.choose("ar", emptySet(), setOf("fr", "de")))
    }
}
