package com.hamzah.blaze.util

import android.graphics.Bitmap
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.max

class TrimBlackBarsTransformation : Transformation() {
    override val cacheKey: String = "trim-black-bars-v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val source = if (input.config == Bitmap.Config.HARDWARE) {
            input.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            input
        }
        val width = source.width
        val height = source.height
        if (width < 8 || height < 8) return source

        var left = 0
        var top = 0
        var right = width - 1
        var bottom = height - 1
        val stepX = max(1, width / 96)
        val stepY = max(1, height / 96)
        val maxVertical = (height * 0.30f).toInt()
        val maxHorizontal = (width * 0.30f).toInt()

        while (top < maxVertical && isDarkRow(source, top, stepX)) top++
        while (bottom > height - maxVertical && isDarkRow(source, bottom, stepX)) bottom--
        while (left < maxHorizontal && isDarkColumn(source, left, stepY)) left++
        while (right > width - maxHorizontal && isDarkColumn(source, right, stepY)) right--

        val cropWidth = right - left + 1
        val cropHeight = bottom - top + 1
        if (cropWidth < width / 2 || cropHeight < height / 2) return source
        if (left == 0 && top == 0 && cropWidth == width && cropHeight == height) return source
        return Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
    }

    private fun isDarkRow(bitmap: Bitmap, y: Int, step: Int): Boolean {
        var dark = 0
        var total = 0
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            val red = pixel shr 16 and 0xFF
            val green = pixel shr 8 and 0xFF
            val blue = pixel and 0xFF
            if (red < 22 && green < 22 && blue < 22) dark++
            total++
            x += step
        }
        return total > 0 && dark.toFloat() / total >= 0.98f
    }

    private fun isDarkColumn(bitmap: Bitmap, x: Int, step: Int): Boolean {
        var dark = 0
        var total = 0
        var y = 0
        while (y < bitmap.height) {
            val pixel = bitmap.getPixel(x, y)
            val red = pixel shr 16 and 0xFF
            val green = pixel shr 8 and 0xFF
            val blue = pixel and 0xFF
            if (red < 22 && green < 22 && blue < 22) dark++
            total++
            y += step
        }
        return total > 0 && dark.toFloat() / total >= 0.98f
    }
}
