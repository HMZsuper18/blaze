package com.hamzah.blaze.util

import java.net.URI

data class SharedLink(
    val url: String,
    val platform: Platform
)

object UrlExtractor {
    private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    fun extract(text: String?): SharedLink? {
        if (text.isNullOrBlank()) return null
        val match = urlRegex.find(text) ?: return null
        val url = match.value.trimEnd('.', ',', ';', ')', ']', '}', '"', '\'')
        val host = runCatching { URI(url).host }.getOrNull()
            ?.lowercase()
            ?.removePrefix("www.")
            ?: return null

        val platform = when {
            host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com") ->
                Platform.YOUTUBE

            host == "tiktok.com" || host.endsWith(".tiktok.com") ->
                Platform.TIKTOK

            host == "instagram.com" || host == "instagr.am" || host.endsWith(".instagram.com") ->
                Platform.INSTAGRAM

            else -> return null
        }

        return SharedLink(url = url, platform = platform)
    }
}
