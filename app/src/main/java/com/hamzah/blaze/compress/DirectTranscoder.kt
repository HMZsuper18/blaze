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
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Fast hardware-only H.264 -> HEVC transcode for clips that fit the target
 * resolution without GPU scaling. Decoder output goes straight to the encoder
 * input surface, AAC audio is copied as-is, and the whole pipeline keeps the
 * encoder queue full. This avoids the Media3/OpenGL round-trip which caps
 * throughput far below what the hardware encoder can do on some phones.
 *
 * Returns a failed Result for unsupported inputs so VideoCompressor can fall
 * back to Media3 Transformer.
 */
object DirectTranscoder {
    private const val TAG = "BlazeCompress"
    private const val VIDEO_MIME = "video/hevc"
    private const val VIDEO_INPUT_MIME = "video/avc"
    private const val AUDIO_MIME_AAC = "audio/mp4a-latm"
    private const val KEY_CSD_0 = "csd-0"
    private const val AUDIO_BUFFER_BYTES = 256 * 1024

    suspend fun transcode(
        file: File,
        info: VideoTrackInfo,
        output: File,
        plan: CompressionPlan,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerStopped = false
        try {
            val vEx = MediaExtractor().apply { setDataSource(file.absolutePath) }
            videoExtractor = vEx
            val vTrack = findTrack(vEx, "video/")
                ?: return@withContext unsupported("No video track")
            vEx.selectTrack(vTrack)
            val inVideoFormat = vEx.getTrackFormat(vTrack)
            val inMime = inVideoFormat.getString(MediaFormat.KEY_MIME)
            if (inMime != VIDEO_INPUT_MIME) return@withContext unsupported("Input $inMime")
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

            val aEx = MediaExtractor().apply { setDataSource(file.absolutePath) }
            audioExtractor = aEx
            var audioTrackIndex = -1
            var inAudioFormat: MediaFormat? = null
            for (index in 0 until aEx.trackCount) {
                val format = aEx.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("audio/")) continue
                if (mime != AUDIO_MIME_AAC || !format.containsKey(KEY_CSD_0)) {
                    return@withContext unsupported("Unsupported audio $mime")
                }
                audioTrackIndex = index
                inAudioFormat = format
                break
            }
            var hasAudio = false
            var outAudioFormat: MediaFormat? = null
            if (audioTrackIndex >= 0 && inAudioFormat != null) {
                val sampleRate = inAudioFormat.optInt(MediaFormat.KEY_SAMPLE_RATE, 0)
                val channels = inAudioFormat.optInt(MediaFormat.KEY_CHANNEL_COUNT, 0)
                val csd = inAudioFormat.getByteBuffer(KEY_CSD_0)
                if (sampleRate <= 0 || channels <= 0 || csd == null) {
                    return@withContext unsupported("Incomplete AAC format")
                }
                aEx.selectTrack(audioTrackIndex)
                val csdCopy = ByteBuffer.allocate(csd.remaining())
                csdCopy.put(csd.duplicate())
                csdCopy.flip()
                outAudioFormat = MediaFormat.createAudioFormat(
                    AUDIO_MIME_AAC,
                    sampleRate,
                    channels
                ).apply {
                    setByteBuffer(KEY_CSD_0, csdCopy)
                    val bitrate = inAudioFormat.optInt(MediaFormat.KEY_BIT_RATE, 0)
                    if (bitrate > 0) setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                }
                hasAudio = true
            } else {
                aEx.release()
                audioExtractor = null
            }

            val frameRate = inVideoFormat.optInt(MediaFormat.KEY_FRAME_RATE, 30)
                .coerceIn(1, 120)
            val rotation = inVideoFormat.optInt(MediaFormat.KEY_ROTATION, 0)
            val encoderFormat = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, plan.videoBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 4)
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                setInteger(
                    MediaFormat.KEY_BITRATE_MODE,
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                )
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
            if (rotation != 0) mux.setOrientationHint(((rotation % 360) + 360) % 360)
            var muxAudioTrack = -1
            if (hasAudio && outAudioFormat != null) {
                muxAudioTrack = mux.addTrack(outAudioFormat)
            }

            enc.start()
            dec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val audioInfo = MediaCodec.BufferInfo()
            var decoderInputDone = false
            var decoderEosSeen = false
            var encoderDone = false
            var videoMuxTrack = -1
            var audioFinished = audioExtractor == null
            val audioBuffer: ByteBuffer? =
                if (hasAudio) ByteBuffer.allocateDirect(AUDIO_BUFFER_BYTES) else null

            fun flushAudio(untilUs: Long) {
                val ext = audioExtractor ?: return
                val buf = audioBuffer ?: return
                if (audioFinished || !muxerStarted || muxAudioTrack < 0) return
                while (!audioFinished) {
                    val ptsUs = ext.sampleTime
                    if (ptsUs < 0 || (untilUs != Long.MAX_VALUE && ptsUs > untilUs)) break
                    buf.clear()
                    val size = ext.readSampleData(buf, 0)
                    if (size < 0) {
                        audioFinished = true
                        break
                    }
                    buf.position(0)
                    buf.limit(size)
                    val flags = ext.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC
                    audioInfo.set(0, size, ptsUs, flags)
                    mux.writeSampleData(muxAudioTrack, buf, audioInfo)
                    ext.advance()
                }
            }

            val durationUs = if (info.durationMs > 0) info.durationMs * 1000L else 0L
            var lastProgressAt = 0L
            var lastPercent = -1
            val context = currentCoroutineContext()

            while (!encoderDone) {
                context.ensureActive()
                var progressed = false

                if (!decoderInputDone) {
                    val inIndex = dec.dequeueInputBuffer(0)
                    if (inIndex >= 0) {
                        val inputBuffer = dec.getInputBuffer(inIndex)!!
                        val sampleSize = vEx.readSampleData(inputBuffer, 0)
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
                            val ptsUs = vEx.sampleTime
                            dec.queueInputBuffer(inIndex, 0, sampleSize, ptsUs, 0)
                            vEx.advance()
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
                        val encoded = enc.getOutputBuffer(encIndex)
                        if (encoded != null) {
                            encoded.position(bufferInfo.offset)
                            encoded.limit(bufferInfo.offset + bufferInfo.size)
                            flushAudio(bufferInfo.presentationTimeUs + 200_000L)
                            mux.writeSampleData(videoMuxTrack, encoded, bufferInfo)
                        }
                        if (durationUs > 0) {
                            val now = SystemClock.elapsedRealtime()
                            val percent = (bufferInfo.presentationTimeUs * 100L / durationUs)
                                .toInt()
                                .coerceIn(0, 99)
                            if (now - lastProgressAt >= 350L || percent == 100) {
                                lastProgressAt = now
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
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

                if (!progressed) Thread.sleep(1)
            }

            if (!muxerStarted) return@withContext unsupported("Encoder produced no format")
            flushAudio(Long.MAX_VALUE)
            mux.stop()
            muxerStopped = true
            onProgress(100)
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
                // A failed or cancelled transcode releases the muxer without
                // stopping it; the caller deletes the partial temp file.
                runCatching { muxer.release() }
            }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int? {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith(prefix)) return index
        }
        return null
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
