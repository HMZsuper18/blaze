package com.hamzah.blaze.compress

data class CompressionPlan(
    val videoBitrate: Int,
    val audioBitrate: Int,
    val scaleToShortSide: Boolean
)

object CompressionPlanner {
    const val MAX_SHORT_SIDE = 720
    const val AUDIO_BITRATE = 128_000
    const val MIN_VIDEO_BITRATE = 280_000
    private const val TARGET_VIDEO_FACTOR = 0.56
    private const val VBR_OVERHEAD = 1.4
    private const val MIN_PREDICTED_SAVINGS = 0.10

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
        val estimatedTotalBps = if (durationMs > 0 && fileSize > 0) {
            ((fileSize * 8_000L) / durationMs).toInt()
        } else {
            0
        }
        val sourceVideoBps = if (info.bitrate > 0) {
            info.bitrate
        } else if (estimatedTotalBps > AUDIO_BITRATE) {
            estimatedTotalBps - AUDIO_BITRATE
        } else {
            estimatedTotalBps
        }

        // Hardware HEVC encoders tend to overshoot low VBR targets by around
        // 40%, so aim for a bit over half the source video rate and cap by
        // resolution. That keeps real savings comfortably above the 5% floor.
        val adapted = if (sourceVideoBps > 0) {
            (sourceVideoBps * TARGET_VIDEO_FACTOR).toInt()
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

    /**
     * Estimates the size of the HEVC result including the typical hardware VBR
     * overshoot. Returns null when there is not enough metadata to estimate.
     */
    fun predictedOutputBytes(info: VideoTrackInfo, fileSize: Long): Long? {
        val plan = plan(info, fileSize)
        val durationMs = when {
            info.durationMs > 0 -> info.durationMs
            fileSize > 0 && info.bitrate > 0 ->
                (fileSize * 8_000L) / (info.bitrate + AUDIO_BITRATE).coerceAtLeast(1)
            else -> return null
        }
        if (durationMs <= 0) return null
        val predictedBps = plan.videoBitrate * VBR_OVERHEAD + plan.audioBitrate
        return (predictedBps * durationMs / 8_000.0).toLong()
    }

    /**
     * True when compression is likely to shave at least 10% off the file.
     * Already-efficient videos are skipped instead of wasting minutes on an
     * encode whose result would be discarded for being too close to the source.
     */
    fun shouldAttempt(info: VideoTrackInfo, fileSize: Long): Boolean {
        if (fileSize <= 0L) return true
        val predicted = predictedOutputBytes(info, fileSize) ?: return true
        return predicted < fileSize * (1.0 - MIN_PREDICTED_SAVINGS)
    }
}
