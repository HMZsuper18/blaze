package com.hamzah.blaze.engine

import org.json.JSONObject

data class MediaProbe(
    val title: String,
    val thumbnail: String?,
    val durationSeconds: Long,
    val language: String?,
    val videoHeights: List<Int>,
    val audioBitrates: List<Int>,
    val manualSubtitles: Set<String>,
    val automaticCaptions: Set<String>,
    val captionLanguages: List<String>,
    val defaultCaptionLanguage: String?,
    val webpageUrl: String?,
    val imageCount: Int = 0
) {
    val hasCaptions: Boolean get() = captionLanguages.isNotEmpty()
    val isImagePost: Boolean get() = imageCount > 0
}

object MediaProbeParser {
    fun parse(json: String): MediaProbe {
        val start = json.indexOf('{')
        val end = json.lastIndexOf('}')
        require(start >= 0 && end > start) { "Could not read video information." }
        val root = JSONObject(json.substring(start, end + 1))

        val title = root.optString("title")
            .ifBlank { root.optString("fulltitle") }
            .ifBlank { "Untitled video" }

        val thumbnail = root.optString("thumbnail").takeIf { it.isNotBlank() }
            ?: root.optJSONArray("thumbnails")?.let { thumbnails ->
                if (thumbnails.length() == 0) null
                else thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url")
                    ?.takeIf { it.isNotBlank() }
            }

        val heights = sortedSetOf<Int>()
        val bitrates = sortedSetOf<Int>()
        val formats = root.optJSONArray("formats")
        if (formats != null) {
            for (index in 0 until formats.length()) {
                val format = formats.optJSONObject(index) ?: continue
                val vcodec = format.optString("vcodec", "none")
                val acodec = format.optString("acodec", "none")
                val height = format.optInt("height", 0)
                val width = format.optInt("width", 0)
                if (vcodec != "none" && height > 0) heights.add(VideoQuality.levelFor(width, height))
                if (vcodec == "none" && acodec != "none") {
                    val abr = format.optInt("abr", 0)
                    val tbr = format.optInt("tbr", 0)
                    val bitrate = if (abr > 0) abr else tbr
                    if (bitrate > 0) bitrates.add(bitrate)
                }
            }
        }
        if (heights.isEmpty()) {
            val height = root.optInt("height", 0)
            val width = root.optInt("width", 0)
            if (height > 0) heights.add(VideoQuality.levelFor(width, height))
        }

        val manual = keysOf(root.optJSONObject("subtitles"))
        val automatic = keysOf(root.optJSONObject("automatic_captions"))
        val languages = SubtitleSelector.availableLanguages(manual, automatic)
        val language = root.optString("language").takeIf { it.isNotBlank() }

        return MediaProbe(
            title = title,
            thumbnail = thumbnail,
            durationSeconds = root.optLong("duration", 0L),
            language = language,
            videoHeights = heights.sortedDescending(),
            audioBitrates = bitrates.sortedDescending(),
            manualSubtitles = manual,
            automaticCaptions = automatic,
            captionLanguages = languages,
            defaultCaptionLanguage = SubtitleSelector.defaultLanguage(language, languages),
            webpageUrl = root.optString("webpage_url").takeIf { it.isNotBlank() }
        )
    }

    private fun keysOf(obj: JSONObject?): Set<String> {
        if (obj == null) return emptySet()
        val keys = mutableSetOf<String>()
        val iterator = obj.keys()
        while (iterator.hasNext()) keys.add(iterator.next())
        return keys
    }
}
