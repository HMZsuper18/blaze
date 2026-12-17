package com.hamzah.blaze.compress

import android.app.ActivityManager
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Splits a long clip into keyframe-aligned parts, encodes them in parallel on
 * separate hardware codec sessions, joins the video samples without re-encoding
 * and muxes an Opus audio track. Temporary files live in the app's internal
 * cache so the slow shared-storage layer is only touched for the final file.
 */
object ParallelTranscoder {
    private const val TAG = "BlazeCompress"
    private const val AUDIO_BITRATE = "36k"
    private const val TEMP_PREFIX = ".blaze-hevc-"

    private data class Segment(
        val startUs: Long,
        val endUs: Long,
        val durationUs: Long
    )

    suspend fun transcode(
        context: Context,
        input: File,
        info: VideoTrackInfo,
        output: File,
        plan: CompressionPlan,
        onProgress: (Int) -> Unit
    ): Result<Unit> = coroutineScope {
        val appContext = context.applicationContext
        val tempDir = appContext.cacheDir
            ?: return@coroutineScope Result.failure(IllegalStateException("No cache folder"))
        val tempBase = "$TEMP_PREFIX${UUID.randomUUID()}"
        val tempFiles = mutableListOf<File>()
        val segmentFiles = mutableListOf<File>()
        var audioFile: File? = null
        cleanupStaleTempFiles(tempDir)
        val audioJob = if (hasAudioTrack(input)) {
            val file = File(tempDir, "$tempBase-audio.opus").also {
                audioFile = it
                tempFiles += it
            }
            async(Dispatchers.IO) {
                FfmpegCli.run(
                    appContext,
                    listOf(
                        "-hide_banner",
                        "-loglevel",
                        "error",
                        "-y",
                        "-i",
                        input.absolutePath,
                        "-vn",
                        "-map",
                        "0:a:0",
                        "-c:a",
                        "libopus",
                        "-b:a",
                        AUDIO_BITRATE,
                        "-vbr",
                        "on",
                        "-compression_level",
                        "2",
                        "-ac",
                        "2",
                        "-ar",
                        "48000",
                        file.absolutePath
                    )
                )
            }
        } else {
            null
        }
        val startedAt = SystemClock.elapsedRealtime()
        try {
            val durationUs = info.durationMs * 1000L
            val segmentCount = chooseSegmentCount(appContext, info)
            val cuts = findCuts(input, durationUs, segmentCount)
            val segments = buildSegments(cuts, durationUs)
            val progressValues = LongArray(segments.size)
            val totalWeight = segments.sumOf { it.durationUs.coerceAtLeast(1L) }
            val progressLock = Any()
            var lastOverall = -1
            fun reportProgress(index: Int, percent: Int) {
                val clamped = percent.coerceIn(0, 100)
                val overall = synchronized(progressLock) {
                    progressValues[index] = segments[index].durationUs.coerceAtLeast(1L) *
                        clamped / 100L
                    val weighted = progressValues.sum()
                    ((weighted.coerceAtMost(totalWeight) * 100L) / totalWeight)
                        .toInt()
                        .coerceIn(0, 99)
                }
                if (overall != lastOverall) {
                    lastOverall = overall
                    runCatching { onProgress(overall) }
                }
            }

            val files = segments.mapIndexed { index, _ ->
                val segmentFile = File(tempDir, "$tempBase-seg$index.mp4")
                tempFiles += segmentFile
                segmentFiles += segmentFile
                index to segmentFile
            }
            coroutineScope {
                files.map { (index, segmentFile) ->
                    async(Dispatchers.IO) {
                        val segment = segments[index]
                        DirectTranscoder.transcodeSegment(
                            input = input,
                            output = segmentFile,
                            startUs = segment.startUs,
                            endUs = segment.endUs,
                            segmentDurationUs = segment.durationUs,
                            rotationDegrees = info.rotationDegrees,
                            plan = plan,
                            onProgress = { percent -> reportProgress(index, percent) }
                        ).getOrThrow()
                    }
                }.awaitAll()
            }
            val segmentsDoneAt = SystemClock.elapsedRealtime()
            Log.i(TAG, "Encoded ${segments.size} segment(s) in ${segmentsDoneAt - startedAt}ms")

            val audioDeferred = audioJob
            if (audioDeferred != null) {
                val audioResult = audioDeferred.await()
                if (audioResult.isFailure) {
                    val error = audioResult.exceptionOrNull()
                    if (error is CancellationException) throw error
                    throw error ?: IllegalStateException("Opus audio encoding failed")
                }
                val opus = audioFile
                    ?: throw IllegalStateException("Missing Opus audio file")
                if (!opus.isFile || opus.length() <= 0L) {
                    throw IllegalStateException("Opus audio output is empty")
                }
            }
            val concatList = File(tempDir, "$tempBase-concat.txt")
            tempFiles += concatList
            concatList.writeText(
                buildString {
                    segmentFiles.forEach { segment ->
                        val escaped = segment.absolutePath.replace("'", "'\\''")
                        append("file '").append(escaped).append("'\n")
                    }
                }
            )
            val muxArgs = mutableListOf(
                "-hide_banner",
                "-loglevel",
                "error",
                "-y",
                "-f",
                "concat",
                "-safe",
                "0",
                "-i",
                concatList.absolutePath
            )
            val opus = audioFile
            if (opus != null) {
                muxArgs += listOf(
                    "-i",
                    opus.absolutePath,
                    "-map",
                    "0:v:0",
                    "-map",
                    "1:a:0",
                    "-c",
                    "copy",
                    output.absolutePath
                )
            } else {
                muxArgs += listOf("-c", "copy", output.absolutePath)
            }
            val mux = FfmpegCli.run(appContext, muxArgs)
            if (mux.isFailure) {
                val error = mux.exceptionOrNull()
                if (error is CancellationException) throw error
                throw error ?: IllegalStateException("Video concat/mux failed")
            }
            Log.i(
                TAG,
                "Joined and muxed in ${SystemClock.elapsedRealtime() - segmentsDoneAt}ms, total " +
                    "${SystemClock.elapsedRealtime() - startedAt}ms"
            )
            runCatching { onProgress(100) }
            Result.success(Unit)
        } catch (cancel: CancellationException) {
            audioJob?.cancel()
            throw cancel
        } catch (error: Throwable) {
            audioJob?.cancel()
            Log.w(TAG, "Parallel transcode failed: ${error.message}")
            Result.failure(error)
        } finally {
            runCatching { audioJob?.cancel() }
            for (file in tempFiles) {
                runCatching { if (file.exists()) file.delete() }
            }
        }
    }

    private fun cleanupStaleTempFiles(directory: File) {
        val threshold = System.currentTimeMillis() - 6 * 60 * 60 * 1000L
        runCatching {
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith(TEMP_PREFIX) &&
                    file.lastModified() < threshold
                ) {
                    file.delete()
                }
            }
        }
    }

    private fun chooseSegmentCount(context: Context, info: VideoTrackInfo): Int {
        if (info.durationMs < 90_000L) return 1
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = activityManager?.isLowRamDevice == true
        val memoryClass = activityManager?.memoryClass ?: 128
        val cores = Runtime.getRuntime().availableProcessors()
        if (lowRam || memoryClass < 128 || cores < 4) return 1
        return when {
            info.shortSide <= 540 && cores >= 6 && memoryClass >= 192 &&
                info.durationMs >= 150_000L -> 3
            cores >= 6 && info.durationMs >= 90_000L -> 2
            cores >= 4 && info.durationMs >= 90_000L -> 2
            else -> 1
        }
    }

    private fun findCuts(input: File, durationUs: Long, wantedCount: Int): List<Long> {
        if (wantedCount <= 1 || durationUs <= 0L) return listOf(0L)
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.absolutePath)
            var videoTrack = -1
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("video/")) {
                    videoTrack = index
                    break
                }
            }
            if (videoTrack < 0) return listOf(0L)
            extractor.selectTrack(videoTrack)
            val cuts = mutableListOf(0L)
            for (index in 1 until wantedCount) {
                val targetUs = durationUs * index / wantedCount
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val keyframeUs = extractor.sampleTime
                if (keyframeUs <= 0L) continue
                if (keyframeUs <= cuts.last() + 5_000_000L) continue
                if (keyframeUs >= durationUs - 5_000_000L) continue
                cuts += keyframeUs
            }
            return cuts.distinct().sorted()
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun buildSegments(cuts: List<Long>, durationUs: Long): List<Segment> {
        return cuts.mapIndexed { index, startUs ->
            val endUs = if (index + 1 < cuts.size) cuts[index + 1] else Long.MAX_VALUE
            val segmentDurationUs = if (endUs == Long.MAX_VALUE) {
                (durationUs - startUs).coerceAtLeast(1L)
            } else {
                (endUs - startUs).coerceAtLeast(1L)
            }
            Segment(startUs, endUs, segmentDurationUs)
        }
    }

    private fun hasAudioTrack(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any { index ->
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                mime != null && mime.startsWith("audio/")
            }
        } catch (error: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }
}
