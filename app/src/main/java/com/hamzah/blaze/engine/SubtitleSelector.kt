package com.hamzah.blaze.engine

data class SubtitleTrack(
    val key: String,
    val auto: Boolean
)

object SubtitleSelector {
    val supportedLanguages = listOf("ar", "en")

    fun availableLanguages(manual: Set<String>, auto: Set<String>): List<String> {
        val all = manual + auto
        return supportedLanguages.filter { language ->
            all.any { it == language || it.startsWith("$language-") }
        }
    }

    fun normalizeLanguage(language: String?): String? {
        val value = language?.lowercase()?.trim().orEmpty()
        return when {
            value.startsWith("ar") -> "ar"
            value.startsWith("en") -> "en"
            else -> null
        }
    }

    fun defaultLanguage(language: String?, available: List<String>): String? {
        val normalized = normalizeLanguage(language)
        if (normalized != null && normalized in available) return normalized
        if ("en" in available) return "en"
        if ("ar" in available) return "ar"
        return null
    }

    fun choose(language: String, manual: Set<String>, auto: Set<String>): SubtitleTrack? {
        val lang = language.lowercase()
        val manualExact = manual.firstOrNull { it == lang }
        val manualRegional = manual.firstOrNull { it.startsWith("$lang-") }
        val autoExact = auto.firstOrNull { it == lang }
        val autoTranslated = auto.firstOrNull { it.startsWith("$lang-") }

        val key = manualExact ?: manualRegional ?: autoExact ?: autoTranslated
            ?: return null
        val isAuto = manualExact == null && manualRegional == null
        return SubtitleTrack(key = key, auto = isAuto)
    }
}
