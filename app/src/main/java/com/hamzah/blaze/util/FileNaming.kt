package com.hamzah.blaze.util

import java.io.File

object FileNaming {
    private val illegalChars = setOf(
        '\\', '/', ':', '*', '?', '"', '<', '>', '|'
    )

    fun sanitizeTitle(raw: String): String {
        val cleaned = buildString(raw.length) {
            var pendingSpace = false
            for (char in raw) {
                if (char.isWhitespace()) {
                    pendingSpace = true
                    continue
                }
                if (char in illegalChars || char.code < 0x20 || char.code == 0x7F) {
                    if (!pendingSpace && isNotEmpty()) append('_')
                    pendingSpace = false
                    continue
                }
                if (pendingSpace && isNotEmpty()) append(' ')
                pendingSpace = false
                append(char)
            }
        }.trim().trim('.', ' ')

        val safe = cleaned.ifBlank { "video" }
        return truncateUtf8(safe, 180).ifBlank { "video" }
    }

    fun uniqueFolder(root: File, platform: Platform, title: String): File {
        val platformDir = File(root, platform.folder)
        var candidate = File(platformDir, title)
        var index = 2
        while (candidate.exists()) {
            candidate = File(platformDir, "$title (${index++})")
        }
        return candidate
    }

    fun truncateUtf8(value: String, maxBytes: Int): String {
        if (value.toByteArray(Charsets.UTF_8).size <= maxBytes) return value
        var bytes = 0
        val builder = StringBuilder()
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            val text = String(Character.toChars(codePoint))
            val size = text.toByteArray(Charsets.UTF_8).size
            if (bytes + size > maxBytes) break
            bytes += size
            builder.append(text)
            index += Character.charCount(codePoint)
        }
        return builder.toString().trim().trim('.', ' ')
    }
}
