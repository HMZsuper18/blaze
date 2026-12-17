package com.hamzah.blaze.compress

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.view.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Direct hardware H.264 -> HEVC video encoder for clips that need no scaling.
 * Decoder output renders straight into the encoder input surface, avoiding the
 * Media3/OpenGL round-trip. Audio is handled separately (Opus via FFmpeg) and
 * the encoded video segments are joined losslessly afterwards.
 */
object DirectTranscoder {
    private const val VIDEO_MIME = "video/hevc"
    private const val VIDEO_INPUT_MIME = "video/avc"

    suspend fun transcodeSegment(
        input: File,
        output: File,
        startUs: Long,
        endUs: Long,
        segmentDurationUs: Long,
        rotationDegrees: Int,
        plan: CompressionPlan,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerStopped = false
        try {
            val ex = MediaExtractor().apply { setDataSource(input.absolutePath) }
            extractor = ex
            var videoTrack = -1
            for (index in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("video/")) {
                    videoTrack = index
                    break
                }
            }
            if (videoTrack < 0) return@withContext unsupported("No video track")
            ex.selectTrack(videoTrack)
            val inVideoFormat = ex.getTrackFormat(videoTrack)
            val inMime = inVideoFormat.getString(MediaFormat.KEY_MIME)
                ?: return@withContext unsupported("Missing mime")
            if (!inMime.equals(VIDEO_INPUT_MIME, ignoreCase = true)) {
                return@withContext unsupported("Input $inMime")
            }
            val width = inVideoFormat.optInt(MediaFormat.KEY_WIDTH, 0)
            val height = inVideoFormat.optInt(MediaFormat.KEY_HEIGHT, 0)
            if (width <= 0 || height <= 0) return@withContext unsupported("Bad dimensions")
            if (width % 2 != 0 || height % 2 != 0) return@withContext unsupported("Odd dimensions")
            if (maxOf(width, height) > 4096) return@withContext unsupported("Too large")
            val colorTransfer = inVideoFormat.optInt(MediaFormat.KEY_COLOR_TRANSFER, 0)
            if (colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084 ||
                colorTransfer == MediaFormat.COLOR_TRANSFER_HLG
            ) {
                return@withContext unsupported("HDR input")
            }

            if (startUs > 0L) {
                ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val actual = ex.sampleTime
                if (actual < 0L || actual < startUs - 1_000L) {
                    return@withContext unsupported("Segment boundary is not a keyframe")
                }
            }

            val frameRate = inVideoFormat.optInt(MediaFormat.KEY_FRAME_RATE, 30)
                .coerceIn(1, 120)
            val encoderFormat = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, plan.videoBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 6)
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                setInteger(
                    MediaFormat.KEY_BITRATE_MODE,
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                )
                // Keep the source colour description so hardware conversion does
                // not shift hues or crush shadows on the re-encoded video.
                copyColorMetadata(inVideoFormat, this)
            }
            val enc = MediaCodec.createEncoderByType(VIDEO_MIME)
            encoder = enc
            enc.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = enc.createInputSurface()
            inputSurface = surface
            val dec = MediaCodec.createDecoderByType(inMime)
            decoder = dec
            dec.configure(inVideoFormat, surface, null, 0)
            val mux = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            if (rotationDegrees != 0) {
                mux.setOrientationHint(((rotationDegrees % 360) + 360) % 360)
            }
            enc.start()
            dec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var decoderInputDone = false
            var decoderEosSeen = false
            var encoderDone = false
            var videoMuxTrack = -1
            var lastProgressAt = 0L
            var lastPercent = -1
            val durationUs = if (segmentDurationUs > 0L) segmentDurationUs else 0L
            val context = currentCoroutineContext()

            while (!encoderDone) {
                context.ensureActive()
                var progressed = false

                if (!decoderInputDone) {
                    val inIndex = dec.dequeueInputBuffer(0)
                    if (inIndex >= 0) {
                        val inputBuffer = dec.getInputBuffer(inIndex)!!
                        val sampleTimeUs = ex.sampleTime
                        if (sampleTimeUs < 0L || (endUs != Long.MAX_VALUE && sampleTimeUs >= endUs)) {
                            dec.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            decoderInputDone = true
                        } else {
                            val sampleSize = ex.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                dec.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                decoderInputDone = true
                            } else {
                                val rebasedPtsUs = (sampleTimeUs - startUs).coerceAtLeast(0L)
                                dec.queueInputBuffer(inIndex, 0, sampleSize, rebasedPtsUs, 0)
                                ex.advance()
                            }
                        }
                        progressed = true
                    }
                }

                val decIndex = dec.dequeueOutputBuffer(bufferInfo, 0)
                if (decIndex >= 0) {
                    dec.releaseOutputBuffer(decIndex, true)
                    if (!decoderEosSeen &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    ) {
                        decoderEosSeen = true
                        enc.signalEndOfInputStream()
                    }
                    progressed = true
                } else if (decIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true
                }

                val encIndex = enc.dequeueOutputBuffer(bufferInfo, 0)
                if (encIndex >= 0) {
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size > 0 && muxerStarted) {
                        val outBuffer = enc.getOutputBuffer(encIndex)
                        if (outBuffer != null) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            mux.writeSampleData(videoMuxTrack, outBuffer, bufferInfo)
                        }
                        if (durationUs > 0L) {
                            val now = SystemClock.elapsedRealtime()
                            val percent = (bufferInfo.presentationTimeUs * 100L / durationUs)
                                .toInt()
                                .coerceIn(0, 99)
                            if (now - lastProgressAt >= 350L) {
                                lastProgressAt = now
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    runCatching { onProgress(percent) }
                                }
                            }
                        }
                    }
                    val end = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    enc.releaseOutputBuffer(encIndex, false)
                    if (end) encoderDone = true
                    progressed = true
                } else if (encIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoMuxTrack = mux.addTrack(enc.outputFormat)
                    mux.start()
                    muxerStarted = true
                    progressed = true
                }

                if (!progressed) {
                    // A short park keeps all three encoders responsive without
                    // burning a full millisecond when the pipeline is waiting.
                    java.util.concurrent.locks.LockSupport.parkNanos(350_000L)
                }
            }

            if (!muxerStarted) return@withContext unsupported("Encoder produced no format")
            mux.stop()
            muxerStopped = true
            runCatching { onProgress(100) }
            Result.success(Unit)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            Result.failure(error)
        } finally {
            runCatching { encoder?.stop() }
            runCatching { decoder?.stop() }
            runCatching { inputSurface?.release() }
            runCatching { decoder?.release() }
            runCatching { encoder?.release() }
            if (muxer != null) {
                if (muxerStarted && !muxerStopped) {
                    // Partial output is deleted by the caller.
                }
                runCatching { muxer.release() }
            }
            runCatching { extractor?.release() }
        }
    }

    private fun copyColorMetadata(source: MediaFormat, target: MediaFormat) {
        val keys = arrayOf(
            "color-standard",
            "color-transfer",
            "color-range",
            "color-space"
        )
        for (key in keys) {
            val value = source.optInt(key, 0)
            if (value != 0) runCatching { target.setInteger(key, value) }
        }
    }

    private fun unsupported(reason: String): Result<Unit> =
        Result.failure(IllegalStateException("Direct transcode unavailable: $reason"))

    private fun MediaFormat.optInt(key: String, default: Int): Int {
        if (!containsKey(key)) return default
        return runCatching { getInteger(key) }
            .recoverCatching { getFloat(key).roundToInt() }
            .getOrDefault(default)
    }
}
