package com.hamzah.blaze.compress

data class CompressionPlan(
    val videoBitrate: Int,
    val audioBitrate: Int,
    val scaleToShortSide: Boolean
)

object CompressionPlanner {
    const val MAX_SHORT_SIDE = 720
    const val AUDIO_BITRATE = 128_000
    private const val MIN_VIDEO_BITRATE = 280_000

    fun plan(info: VideoTrackInfo, fileSize: Long): CompressionPlan {
        val sourceShortSide = info.shortSide
        val scale = sourceShortSide > MAX_SHORT_SIDE
        val outputShortSide = minOf(sourceShortSide, MAX_SHORT_SIDE)

        val baseBitrate = when {
            outputShortSide >= 720 -> 1_800_000
            outputShortSide >= 540 -> 1_200_000
            outputShortSide >= 360 -> 800_000
            else -> 500_000
        }

        val durationMs = info.durationMs
        val estimatedTotalBps = if (durationMs > 0) {
            ((fileSize * 8_000L) / durationMs).toInt()
        } else {
            0
        }
        val sourceBps = if (info.bitrate > 0) info.bitrate else estimatedTotalBps
        val sourceVideoBps = if (sourceBps > AUDIO_BITRATE + 80_000) {
            sourceBps - AUDIO_BITRATE
        } else {
            sourceBps
        }

        // Target roughly 70% of the source video bitrate, so a file that is
        // already very efficient is never inflated, and cap it by resolution.
        val adapted = if (sourceVideoBps > 0) {
            (sourceVideoBps * 0.70).toInt()
        } else {
            baseBitrate
        }
        val target = minOf(baseBitrate, adapted)
            .coerceAtLeast(MIN_VIDEO_BITRATE)

        return CompressionPlan(
            videoBitrate = target,
            audioBitrate = AUDIO_BITRATE,
            scaleToShortSide = scale
        )
    }
}
