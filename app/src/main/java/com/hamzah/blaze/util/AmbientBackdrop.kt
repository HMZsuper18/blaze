package com.hamzah.blaze.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import io.github.anilbeesetti.nextlib.mediainfo.MediaThumbnailRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A tiny, already-soft colour source for ambient mode.
 *
 * [frame] is intentionally very small (for example 48x27 for video or 96x96 for
 * artwork) and is used only to calculate the colour. [palette]'s first entry is
 * the single ambient colour: the most common colour when one clearly dominates
 * the frame, otherwise the average colour of the frame.
 */
@Immutable
data class AmbientSnapshot(
    val frame: ImageBitmap,
    val palette: List<Color>
)

/**
 * TV-style bias lighting behind the player: the frame's most common colour (or
 * its average when no single colour dominates), spread across the background
 * as one soft light with a gentle glow and a smooth cross-fade. Unlike a
 * blurred copy of the video, it carries no picture details, shapes or moving
 * objects, so the content stays focused on the video/artwork in front.
 */
@Composable
fun AmbientBackdrop(
    snapshot: AmbientSnapshot?,
    palette: List<Color>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) {
        Box(modifier.background(MaterialTheme.colorScheme.background))
        return
    }
    val target = snapshot?.palette?.firstOrNull()
        ?: palette.firstOrNull()
        ?: Color(0xFF232327)
    val base by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 1100),
        label = "ambient-color"
    )
    val glow = lerp(base, Color.White, 0.08f)
    val edge = lerp(base, Color.Black, 0.22f)
    Box(modifier.background(edge)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(glow, base, edge),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.maxDimension * 0.70f
                )
            )
        }
        // Subtle scrim: keeps controls readable without introducing patterns.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.14f),
                        0.5f to Color.Black.copy(alpha = 0.05f),
                        1f to Color.Black.copy(alpha = 0.26f)
                    )
                )
        )
    }
}

/**
 * Samples low-resolution frames from a local video file on a background thread.
 * This runs independently of the displayed SurfaceView, so ambient mode never
 * depends on TextureView or on reading pixels back from the video surface.
 */
class AmbientFrameSampler(
    private val file: File,
    private val targetWidth: Int = 48,
    private val targetHeight: Int = 27
) : Closeable {
    private var retriever: MediaMetadataRetriever? = null
    private var fallbackRetriever: MediaThumbnailRetriever? = null
    private var fallbackUnavailable = false

    private fun ensureRetriever(): MediaMetadataRetriever? {
        retriever?.let { return it }
        return runCatching {
            MediaMetadataRetriever().also {
                it.setDataSource(file.absolutePath)
                retriever = it
            }
        }.getOrNull()
    }

    private fun ensureFallbackRetriever(): MediaThumbnailRetriever? {
        fallbackRetriever?.let { return it }
        if (fallbackUnavailable) return null
        return runCatching {
            MediaThumbnailRetriever().also {
                it.setDataSource(file.absolutePath)
                fallbackRetriever = it
            }
        }.onFailure { fallbackUnavailable = true }.getOrNull()
    }

    fun sample(positionMs: Long): AmbientSnapshot? {
        val timeUs = positionMs.coerceAtLeast(0L) * 1000L
        val raw = runCatching {
            val active = ensureRetriever()
            if (active == null) {
                null
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                active.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetWidth,
                    targetHeight
                )
            } else {
                null
            }
        }.getOrNull() ?: runCatching {
            retriever?.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull() ?: runCatching {
            // Huawei/older devices cannot decode AV1 in MediaMetadataRetriever.
            // NextLib's FFmpeg/dav1d retriever produces the same low-cost colour
            // sample in software so ambient mode still follows the scene.
            ensureFallbackRetriever()?.getFrameAtTime(timeUs)
        }.getOrNull() ?: return null

        val scaled = if (raw.width > targetWidth * 2 || raw.height > targetHeight * 2) {
            val ratio = minOf(
                targetWidth.toFloat() / raw.width,
                targetHeight.toFloat() / raw.height
            )
            val outWidth = max(1, (raw.width * ratio).roundToInt())
            val outHeight = max(1, (raw.height * ratio).roundToInt())
            val resized = Bitmap.createScaledBitmap(raw, outWidth, outHeight, true)
            if (resized !== raw) raw.recycle()
            resized
        } else {
            raw
        }
        val enhanced = enhanceForAmbient(scaled)
        if (enhanced !== scaled) scaled.recycle()
        val palette = extractPalette(enhanced)
        return AmbientSnapshot(enhanced.asImageBitmap(), palette)
    }

    override fun close() {
        runCatching { retriever?.release() }
        retriever = null
        runCatching { fallbackRetriever?.release() }
        fallbackRetriever = null
    }
}

object AmbientImages {
    /** Loads a local cover/thumbnail image as a small ambient snapshot. */
    fun load(file: File?, targetSize: Int = 96): AmbientSnapshot? {
        if (file == null || !file.isFile) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val largest = max(bounds.outWidth, bounds.outHeight)
            while (largest / (sample * 2) >= targetSize) sample *= 2
            val decoded = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            ) ?: return null
            val ratio = targetSize.toFloat() / max(decoded.width, decoded.height).coerceAtLeast(1)
            val width = max(1, (decoded.width * ratio).roundToInt())
            val height = max(1, (decoded.height * ratio).roundToInt())
            val small = Bitmap.createScaledBitmap(decoded, width, height, true)
            if (small !== decoded) decoded.recycle()
            val enhanced = enhanceForAmbient(small)
            if (enhanced !== small) small.recycle()
            AmbientSnapshot(enhanced.asImageBitmap(), extractPalette(enhanced))
        }.getOrNull()
    }
}

/** Suspend helpers so callers can sample without blocking the main thread. */
suspend fun AmbientFrameSampler.sampleAsync(positionMs: Long): AmbientSnapshot? =
    withContext(Dispatchers.IO) { sample(positionMs) }

internal fun enhanceForAmbient(input: Bitmap): Bitmap {
    val output = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(output)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        val matrix = ColorMatrix()
        matrix.setSaturation(1.45f)
        matrix.postConcat(ColorMatrix().apply { setScale(1.06f, 1.06f, 1.06f, 1f) })
        colorFilter = ColorMatrixColorFilter(matrix)
    }
    canvas.drawBitmap(input, 0f, 0f, paint)
    return output
}

internal fun extractPalette(bitmap: Bitmap): List<Color> {
    val counts = IntArray(4096)
    val sumRed = LongArray(4096)
    val sumGreen = LongArray(4096)
    val sumBlue = LongArray(4096)
    var totalCount = 0L
    var totalRed = 0L
    var totalGreen = 0L
    var totalBlue = 0L

    val stepX = max(1, bitmap.width / 32)
    val stepY = max(1, bitmap.height / 32)
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            val alpha = pixel ushr 24 and 0xFF
            if (alpha > 180) {
                val red = pixel shr 16 and 0xFF
                val green = pixel shr 8 and 0xFF
                val blue = pixel and 0xFF
                // 16 levels per channel: coarse enough that similar colours
                // share a bucket, fine enough to keep the dominant hue.
                val key = ((red shr 4) shl 8) or ((green shr 4) shl 4) or (blue shr 4)
                counts[key]++
                sumRed[key] += red
                sumGreen[key] += green
                sumBlue[key] += blue
                totalCount++
                totalRed += red
                totalGreen += green
                totalBlue += blue
            }
            x += stepX
        }
        y += stepY
    }

    if (totalCount == 0L) {
        return listOf(Color(0xFF232327))
    }

    var dominantKey = 0
    var dominantCount = 0
    for (index in counts.indices) {
        if (counts[index] > dominantCount) {
            dominantCount = counts[index]
            dominantKey = index
        }
    }

    // If one colour covers at least 35% of the frame, spread that common colour;
    // otherwise blend all pixels into the frame average.
    val useDominant = dominantCount.toFloat() / totalCount.toFloat() >= 0.35f
    val raw = if (useDominant) {
        val count = dominantCount.toFloat()
        Color(
            (sumRed[dominantKey] / count / 255f).coerceIn(0f, 1f),
            (sumGreen[dominantKey] / count / 255f).coerceIn(0f, 1f),
            (sumBlue[dominantKey] / count / 255f).coerceIn(0f, 1f)
        )
    } else {
        val count = totalCount.toFloat()
        Color(
            (totalRed / count / 255f).coerceIn(0f, 1f),
            (totalGreen / count / 255f).coerceIn(0f, 1f),
            (totalBlue / count / 255f).coerceIn(0f, 1f)
        )
    }
    return listOf(liftColor(raw))
}

private fun liftColor(color: Color): Color {
    val maximum = maxOf(color.red, color.green, color.blue)
    if (maximum <= 0.01f) return Color(0.07f, 0.07f, 0.08f)
    val lift = 0.12f
    return Color(
        (color.red + (color.red / maximum) * lift).coerceIn(0f, 1f),
        (color.green + (color.green / maximum) * lift).coerceIn(0f, 1f),
        (color.blue + (color.blue / maximum) * lift).coerceIn(0f, 1f)
    )
}
