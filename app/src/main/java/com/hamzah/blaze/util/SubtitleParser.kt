package com.hamzah.blaze.util

import java.io.File

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleParser {
    private val tagRegex = Regex("</?[^>]+>")
    private val styleRegex = Regex("""\{[^}]*\}""")
    private val timestampRegex = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})"""
    )

    fun parse(file: File?): List<SubtitleCue> {
        if (file == null || !file.isFile) return emptyList()
        return runCatching {
            val lines = file.readText().replace("\r\n", "\n").replace('\r', '\n').lines()
            val cues = mutableListOf<SubtitleCue>()
            var index = 0
            while (index < lines.size) {
                val line = lines[index].trim()
                val match = timestampRegex.find(line)
                if (match == null) {
                    index++
                    continue
                }
                val start = toMillis(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
                val end = toMillis(match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8])
                index++
                val textLines = mutableListOf<String>()
                while (index < lines.size && lines[index].isNotBlank()) {
                    val text = lines[index]
                        .replace(tagRegex, "")
                        .replace(styleRegex, "")
                        .replace("&nbsp;", " ")
                        .replace("&amp;", "&")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&quot;", "\"")
                        .trim()
                    if (text.isNotEmpty()) textLines += text
                    index++
                }
                val text = textLines.joinToString("\n").trim()
                if (text.isNotEmpty() && end > start) {
                    cues += SubtitleCue(start, end, text)
                }
                index++
            }
            normalize(cues)
        }.getOrDefault(emptyList())
    }

    private fun normalize(input: List<SubtitleCue>): List<SubtitleCue> {
        if (input.isEmpty()) return emptyList()
        val sorted = input.sortedBy { it.startMs }
        val merged = mutableListOf<SubtitleCue>()
        for (cue in sorted) {
            val previous = merged.lastOrNull()
            if (previous != null && previous.text == cue.text) {
                merged[merged.lastIndex] = previous.copy(
                    endMs = maxOf(previous.endMs, cue.endMs)
                )
                continue
            }
            merged += cue
        }
        val result = mutableListOf<SubtitleCue>()
        for (index in merged.indices) {
            val cue = merged[index]
            val nextStart = merged.getOrNull(index + 1)?.startMs
            val end = if (nextStart != null && cue.endMs > nextStart) {
                maxOf(cue.startMs + 150L, nextStart - 1L)
            } else {
                cue.endMs
            }
            if (end > cue.startMs) {
                result += cue.copy(endMs = end)
            }
        }
        return result
    }

    private fun toMillis(hours: String, minutes: String, seconds: String, millis: String): Long {
        return hours.toLong() * 3_600_000L +
            minutes.toLong() * 60_000L +
            seconds.toLong() * 1_000L +
            millis.toLong()
    }
}
