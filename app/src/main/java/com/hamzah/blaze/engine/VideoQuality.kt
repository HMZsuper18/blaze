package com.hamzah.blaze.engine

/**
 * Quality levels are expressed by the short side so a portrait 720x1280 video
 * is shown and matched as 720p instead of 1280p.
 */
object VideoQuality {
    fun levelFor(width: Int, height: Int): Int {
        if (height <= 0) return 0
        return if (width in 1 until height) width else height
    }

    fun qualityLevels(heights: List<Int>): List<Int> =
        heights.filter { it > 0 }.distinct().sortedDescending()

    fun defaultQuality(heights: List<Int>, target: Int = 720): Int? {
        val levels = qualityLevels(heights)
        if (levels.isEmpty()) return null
        return levels.firstOrNull { it <= target } ?: levels.last()
    }

    /**
     * Resolves a requested quality against what a video actually offers: exact
     * level when present, otherwise the best below it, or the smallest above.
     */
    fun resolveQuality(requested: Int?, heights: List<Int>): Int? {
        val levels = qualityLevels(heights)
        if (levels.isEmpty()) return requested
        val target = requested ?: return defaultQuality(levels)
        if (target in levels) return target
        return levels.firstOrNull { it <= target } ?: levels.last()
    }

    fun selectableHeights(available: List<Int>, selected: Int?, maxLevel: Int = 1080): List<Int> {
        val levels = qualityLevels(available)
        val capped = levels.filter { it <= maxLevel }
        val base = if (capped.isNotEmpty()) capped else levels.take(1)
        return if (selected != null && selected > 0 && selected !in base) {
            (base + selected).distinct().sortedDescending()
        } else {
            base
        }
    }

    /**
     * yt-dlp format selector that works for landscape and portrait videos,
     * prefers H.264/MP4 up to [height], and always ends with a usable fallback.
     */
    fun formatSelector(height: Int?): String {
        val cap = (height ?: 1080).coerceIn(144, 2160)
        val capSelectors = listOf(
            "bv*[height<=$cap][vcodec^=avc1]+ba[acodec^=mp4a]",
            "bv*[width<=$cap][height>$cap][vcodec^=avc1]+ba[acodec^=mp4a]",
            "bv*[height<=$cap][ext=mp4]+ba[ext=m4a]",
            "bv*[width<=$cap][height>$cap][ext=mp4]+ba[ext=m4a]",
            "b[height<=$cap][ext=mp4]",
            "b[width<=$cap][height>$cap][ext=mp4]",
            "bv*[height<=$cap]+ba",
            "bv*[width<=$cap][height>$cap]+ba",
            "b[height<=$cap]",
            "b[width<=$cap][height>$cap]",
            "bv*[height<=$cap]",
            "b"
        )
        return capSelectors.joinToString("/")
    }

    fun matchesCap(width: Int, height: Int, cap: Int): Boolean {
        if (height <= 0) return false
        return height <= cap || (width > 0 && width <= cap && height > cap)
    }
}
