package com.hamzah.blaze.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A tiny, already-soft colour source for ambient mode.
 *
 * [frame] is intentionally very small (for example 48x27 for video or 96x96 for
 * artwork). Scaling a low resolution bitmap with bilinear filtering gives a soft
 * wash on every Android version, including API 24-30 where RenderEffect blur is
 * not available. [palette] holds up to four representative colours used when no
 * frame is available (for example audio without cover art).
 */
@Immutable
data class AmbientSnapshot(
    val frame: ImageBitmap,
    val palette: List<Color>
)

/**
 * Draws YouTube-style ambient lighting behind the player: a stretched, blurred
 * frame with a dark scrim, cross-fading as new frames arrive. When no frame is
 * available it draws soft palette blobs instead. All colours and scrims are
 * dark-theme friendly; the caller decides whether ambient mode is enabled.
 */
@Composable
fun AmbientBackdrop(
    snapshot: AmbientSnapshot?,
    palette: List<Color>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    phase: Float = 0f,
    frameAlpha: Float = 0.80f
) {
    if (!enabled) {
        Box(modifier.background(MaterialTheme.colorScheme.background))
        return
    }
    Box(modifier.background(Color(0xFF070709))) {
        if (snapshot != null) {
            Crossfade(
                targetState = snapshot,
                animationSpec = tween(durationMillis = 700),
                label = "ambient-snapshot"
            ) { current ->
                Image(
                    bitmap = current.frame,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                            alpha = frameAlpha
                        }
                        .blur(52.dp)
                )
            }
        } else if (palette.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color(0xFF070709))
                palette.forEachIndexed { index, color ->
                    val drift = phase * (0.12f + index * 0.02f) + index * 1.73f
                    val x = center.x + cos(drift) * size.width * (0.19f + index * 0.04f)
                    val y = center.y + sin(drift * 0.83f + index) * size.height * 0.22f
                    val radius = size.maxDimension * (0.46f + index * 0.05f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                color.copy(alpha = 0.46f),
                                color.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            center = Offset(x, y),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(x, y),
                        blendMode = BlendMode.Screen
                    )
                }
            }
        }

        // Dark scrim: keeps the glow subtle and keeps player text legible.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.40f),
                        0.45f to Color.Black.copy(alpha = 0.18f),
                        1f to Color.Black.copy(alpha = 0.66f)
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0f to Color.Transparent,
                        0.58f to Color.Black.copy(alpha = 0.22f),
                        1f to Color.Black.copy(alpha = 0.64f)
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

    private fun ensureRetriever(): MediaMetadataRetriever? {
        retriever?.let { return it }
        return runCatching {
            MediaMetadataRetriever().also {
                it.setDataSource(file.absolutePath)
                retriever = it
            }
        }.getOrNull()
    }

    fun sample(positionMs: Long): AmbientSnapshot? {
        val active = ensureRetriever() ?: return null
        val timeUs = positionMs.coerceAtLeast(0L) * 1000L
        val raw = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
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
            active.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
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
    data class Bucket(
        var count: Int = 0,
        var red: Long = 0,
        var green: Long = 0,
        var blue: Long = 0,
        var saturation: Float = 0f,
        var luminance: Float = 0f
    )

    val buckets = HashMap<Int, Bucket>()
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
                val maximum = maxOf(red, green, blue)
                val minimum = minOf(red, green, blue)
                val saturation = (maximum - minimum) / 255f
                val luminance = (red * 0.2126f + green * 0.7152f + blue * 0.0722f) / 255f
                if (luminance > 0.04f) {
                    val key = (red / 32 shl 10) or (green / 32 shl 5) or (blue / 32)
                    val bucket = buckets.getOrPut(key) { Bucket() }
                    bucket.count++
                    bucket.red += red
                    bucket.green += green
                    bucket.blue += blue
                    bucket.saturation += saturation
                    bucket.luminance += luminance
                }
            }
            x += stepX
        }
        y += stepY
    }

    val ranked = buckets.values
        .filter { it.count >= 2 }
        .sortedByDescending { bucket ->
            val count = bucket.count.toFloat()
            val saturation = bucket.saturation / count
            val luminance = bucket.luminance / count
            count * (0.40f + saturation) * (1f - abs(luminance - 162f / 255f) * 0.8f)
        }
        .map { bucket ->
            val count = bucket.count.toFloat()
            liftColor(
                Color(
                    (bucket.red / count / 255f).coerceIn(0f, 1f),
                    (bucket.green / count / 255f).coerceIn(0f, 1f),
                    (bucket.blue / count / 255f).coerceIn(0f, 1f)
                )
            )
        }

    val picked = ArrayList<Color>(4)
    for (candidate in ranked) {
        if (picked.none { colorDistance(it, candidate) < 0.12f }) picked += candidate
        if (picked.size == 4) break
    }
    return picked
}

private fun liftColor(color: Color): Color {
    val maximum = maxOf(color.red, color.green, color.blue)
    if (maximum <= 0.01f) return color
    val lift = 0.12f
    return Color(
        (color.red + (color.red / maximum) * lift).coerceIn(0f, 1f),
        (color.green + (color.green / maximum) * lift).coerceIn(0f, 1f),
        (color.blue + (color.blue / maximum) * lift).coerceIn(0f, 1f)
    )
}

private fun colorDistance(first: Color, second: Color): Float {
    val red = first.red - second.red
    val green = first.green - second.green
    val blue = first.blue - second.blue
    return red * red + green * green + blue * blue
}
