package com.hamzah.blaze.util

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

object AudioWaveform {
    private const val BARS = 28
    private const val MAX_SECONDS = 300
    private val cache = ConcurrentHashMap<String, List<Float>>()

    suspend fun get(file: File, bars: Int = BARS): List<Float> = withContext(Dispatchers.IO) {
        val key = "${file.absolutePath}:${file.lastModified()}:$bars"
        cache[key]?.let { return@withContext it }
        val decoded = runCatching { decode(file, bars) }.getOrNull()
        val result = if (decoded.isNullOrEmpty()) fallback(file, bars) else decoded
        cache[key] = result
        result
    }

    fun placeholder(file: File, bars: Int = BARS): List<Float> = fallback(file, bars)

    private fun decode(file: File, bars: Int): List<Float> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = index
                    format = candidate
                    break
                }
            }
            if (trackIndex < 0 || format == null) return emptyList()
            extractor.selectTrack(trackIndex)

            val sampleRate = format.optInt(MediaFormat.KEY_SAMPLE_RATE, 44_100)
            val channelCount = format.optInt(MediaFormat.KEY_CHANNEL_COUNT, 2)
            val maxFrames = sampleRate.toLong() * channelCount * MAX_SECONDS

            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                val chunks = ArrayList<Float>(4096)
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
                var outputChannels = channelCount
                var inputDone = false
                var outputDone = false
                var frames = 0L

                while (!outputDone && frames < maxFrames) {
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(10_000)
                        if (inputIndex >= 0) {
                            val buffer = codec.getInputBuffer(inputIndex)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    size,
                                    extractor.sampleTime,
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }

                    val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                    if (outputIndex >= 0) {
                        if (info.size > 0) {
                            val buffer = codec.getOutputBuffer(outputIndex)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val amplitude = rms(buffer, pcmEncoding)
                            val samples = info.size / if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                            frames += (samples / outputChannels.coerceAtLeast(1)).toLong()
                            if (amplitude > 0f) chunks.add(amplitude)
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outputFormat = codec.outputFormat
                        pcmEncoding = outputFormat.optInt(
                            MediaFormat.KEY_PCM_ENCODING,
                            AudioFormat.ENCODING_PCM_16BIT
                        )
                        outputChannels = outputFormat.optInt(
                            MediaFormat.KEY_CHANNEL_COUNT,
                            channelCount
                        )
                    }
                }

                if (chunks.isEmpty()) return emptyList()
                return resample(chunks, bars)
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private fun rms(buffer: java.nio.ByteBuffer, encoding: Int): Float {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0.0
        var count = 0
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floats = buffer.asFloatBuffer()
            while (floats.hasRemaining()) {
                val value = floats.get().toDouble()
                sum += value * value
                count++
            }
        } else {
            val shorts = buffer.asShortBuffer()
            while (shorts.hasRemaining()) {
                val value = shorts.get() / 32768.0
                sum += value * value
                count++
            }
        }
        if (count == 0) return 0f
        return sqrt(sum / count).toFloat().coerceIn(0f, 1f)
    }

    private fun resample(chunks: List<Float>, bars: Int): List<Float> {
        if (chunks.isEmpty()) return fallbackCache(bars)
        val result = FloatArray(bars)
        for (bar in 0 until bars) {
            val start = bar * chunks.size / bars
            val end = ((bar + 1) * chunks.size / bars).coerceAtLeast(start + 1)
            var sum = 0f
            var count = 0
            for (index in start until end.coerceAtMost(chunks.size)) {
                sum += chunks[index]
                count++
            }
            result[bar] = if (count > 0) sum / count else 0f
        }
        val peak = result.maxOrNull()?.coerceAtLeast(0.001f) ?: 1f
        return result.map { value ->
            sqrt((value / peak).toDouble()).toFloat().coerceIn(0.08f, 1f)
        }
    }

    private fun fallback(file: File, bars: Int): List<Float> {
        var seed = file.absolutePath.hashCode().toLong() xor file.length()
        return List(bars) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val value = ((seed ushr 33).toInt() and 0x7fffffff) / Int.MAX_VALUE.toFloat()
            0.18f + value * 0.78f
        }
    }

    private fun fallbackCache(bars: Int): List<Float> = List(bars) { 0.2f }

    private fun MediaFormat.optInt(key: String, fallback: Int): Int {
        return if (containsKey(key)) getInteger(key) else fallback
    }
}
