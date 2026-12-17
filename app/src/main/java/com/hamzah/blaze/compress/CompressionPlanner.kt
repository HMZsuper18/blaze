package com.hamzah.blaze.compress

data class CompressionPlan(
    val videoBitrate: Int,
    val audioBitrate: Int,
    val scaleToShortSide: Boolean
)

object CompressionPlanner {
    const val MAX_SHORT_SIDE = 720
    const val AUDIO_BITRATE = 36_000
    const val MIN_VIDEO_BITRATE = 80_000
    private const val TARGET_VIDEO_FACTOR = 0.42
    private const val MIN_QUALITY_BITS_PER_PIXEL = 0.0095
    private const val VBR_OVERHEAD = 1.32
    private const val MIN_PREDICTED_SAVINGS = 0.45

    fun plan(info: VideoTrackInfo, fileSize: Long): CompressionPlan {
        val sourceShortSide = info.shortSide
        val scale = sourceShortSide > MAX_SHORT_SIDE
        val outputShortSide = minOf(sourceShortSide, MAX_SHORT_SIDE)
        val fps = info.fps.coerceIn(1, 120)

        val baseBitrate = when {
            outputShortSide >= 720 -> 1_800_000
            outputShortSide >= 540 -> 1_200_000
            outputShortSide >= 360 -> 800_000
            else -> 500_000
        }
        val scaleFactor = minOf(1f, MAX_SHORT_SIDE.toFloat() / sourceShortSide.toFloat())
        val outputPixels = info.width.toDouble() * scaleFactor *
            info.height.toDouble() * scaleFactor
        val minQualityBitrate = (outputPixels * fps * MIN_QUALITY_BITS_PER_PIXEL)
            .toInt()
            .coerceAtLeast(MIN_VIDEO_BITRATE)

        val durationMs = info.durationMs
        val estimatedTotalBps = if (durationMs > 0L && fileSize > 0) {
            ((fileSize * 8_000L) / durationMs).toInt()
        } else {
            0
        }
        val sourceVideoBps = if (info.bitrate > 0) {
            info.bitrate
        } else if (estimatedTotalBps > 128_000) {
            estimatedTotalBps - 128_000
        } else {
            estimatedTotalBps
        }

        // Shoot for roughly half of the source video rate: HEVC hardware
        // encoders usually land above low VBR targets, and Opus audio trims
        // the audio track enough to reach at least 50% smaller files while
        // keeping the picture close to the original.
        val adapted = if (sourceVideoBps > 0) {
            (sourceVideoBps * TARGET_VIDEO_FACTOR).toInt()
        } else {
            baseBitrate
        }
        val target = minOf(baseBitrate, adapted)
            .coerceAtLeast(minQualityBitrate)

        return CompressionPlan(
            videoBitrate = target,
            audioBitrate = AUDIO_BITRATE,
            scaleToShortSide = scale
        )
    }

    /**
     * Estimates the size of the HEVC + Opus result including typical hardware
     * VBR overshoot. Returns null when there is not enough metadata to estimate.
     */
    fun predictedOutputBytes(info: VideoTrackInfo, fileSize: Long): Long? {
        val plan = plan(info, fileSize)
        val durationMs = when {
            info.durationMs > 0 -> info.durationMs
            fileSize > 0 && info.bitrate > 0 ->
                (fileSize * 8_000L) / (info.bitrate + 128_000).coerceAtLeast(1)
            else -> return null
        }
        if (durationMs <= 0) return null
        val predictedBps = plan.videoBitrate * VBR_OVERHEAD + plan.audioBitrate + 3_000
        return (predictedBps * durationMs / 8_000.0).toLong()
    }

    /**
     * True when compression is likely to save at least 45% of the file.
     * Already-efficient videos are skipped instead of wasting minutes on an
     * encode whose result would barely shrink.
     */
    fun shouldAttempt(info: VideoTrackInfo, fileSize: Long): Boolean {
        if (fileSize <= 0L) return true
        val predicted = predictedOutputBytes(info, fileSize) ?: return true
        return predicted < fileSize * (1.0 - MIN_PREDICTED_SAVINGS)
    }
}
