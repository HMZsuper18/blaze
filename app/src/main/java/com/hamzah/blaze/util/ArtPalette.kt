package com.hamzah.blaze.util

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import com.hamzah.blaze.ui.theme.BlazeRed
import com.hamzah.blaze.ui.theme.BlazeYellow
import java.io.File
import kotlin.math.abs

data class ArtColors(val colors: List<Color>) {
    val primary: Color get() = colors.firstOrNull() ?: BlazeYellow
    val secondary: Color get() = colors.getOrNull(1) ?: primary
    val accent: Color get() = colors.getOrNull(2) ?: secondary

    companion object {
        val Default = ArtColors(
            listOf(
                BlazeYellow,
                BlazeRed,
                Color(0xFF6C63FF),
                Color(0xFF39C6C0)
            )
        )
    }
}

object ArtPalette {
    fun from(file: File?): ArtColors {
        if (file == null || !file.isFile) return ArtColors.Default
        val options = BitmapFactory.Options().apply {
            inSampleSize = 4
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }
            .getOrNull() ?: return ArtColors.Default
        return try {
            val buckets = HashMap<Int, Bucket>()
            val stepX = (bitmap.width / 48).coerceAtLeast(1)
            val stepY = (bitmap.height / 48).coerceAtLeast(1)
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    val pixel = bitmap.getPixel(x, y)
                    val alpha = pixel ushr 24 and 0xFF
                    if (alpha > 200) {
                        val red = pixel shr 16 and 0xFF
                        val green = pixel shr 8 and 0xFF
                        val blue = pixel and 0xFF
                        val maximum = maxOf(red, green, blue)
                        val minimum = minOf(red, green, blue)
                        val saturation = (maximum - minimum) / 255f
                        val luminance = (red * 0.2126f + green * 0.7152f + blue * 0.0722f) / 255f
                        if (luminance in 0.06f..0.94f) {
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
                .filter { it.count >= 3 }
                .sortedByDescending { bucket ->
                    val sampleCount = bucket.count.toFloat()
                    val saturation = bucket.saturation / sampleCount
                    val luminance = bucket.luminance / sampleCount
                    sampleCount * (0.35f + saturation) * (1f - abs(luminance - 0.52f) * 0.9f)
                }
                .map { bucket ->
                    val count = bucket.count.toFloat()
                    vivid(
                        Color(
                            (bucket.red / count / 255f).coerceIn(0f, 1f),
                            (bucket.green / count / 255f).coerceIn(0f, 1f),
                            (bucket.blue / count / 255f).coerceIn(0f, 1f)
                        )
                    )
                }

            val picked = ArrayList<Color>(4)
            ranked.forEach { candidate ->
                if (picked.none { distance(it, candidate) < 0.18f }) picked += candidate
            }
            while (picked.size < 4) picked += ArtColors.Default.colors[picked.size]
            ArtColors(picked.take(4))
        } finally {
            bitmap.recycle()
        }
    }

    private fun vivid(color: Color): Color {
        val maximum = maxOf(color.red, color.green, color.blue)
        if (maximum <= 0.01f) return color
        val lift = 0.16f
        return Color(
            (color.red + (color.red / maximum) * lift).coerceIn(0f, 1f),
            (color.green + (color.green / maximum) * lift).coerceIn(0f, 1f),
            (color.blue + (color.blue / maximum) * lift).coerceIn(0f, 1f),
            color.alpha
        )
    }

    private fun distance(first: Color, second: Color): Float {
        val red = first.red - second.red
        val green = first.green - second.green
        val blue = first.blue - second.blue
        return red * red + green * green + blue * blue
    }

    private class Bucket {
        var count = 0
        var red = 0L
        var green = 0L
        var blue = 0L
        var saturation = 0f
        var luminance = 0f
    }
}
