package com.hamzah.blaze.transfer

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import kotlin.math.sqrt

class QrCodeTest {
    @Test
    fun yellowQrWithCenterBadgeStillDecodes() {
        val endpoint = QrEndpoint(
            host = "192.168.1.42",
            port = 45678,
            fingerprint = "ab".repeat(32),
            name = "تليفون أحمد",
            model = "Xiaomi 14"
        )
        val payload = TransferProtocol.encodeQr(endpoint)
        val size = 720
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, hints)
        val width = matrix.width
        val height = matrix.height
        val yellow = 0xFFFFC400.toInt()
        val dark = 0xFF141008.toInt()
        val pixels = IntArray(width * height) { yellow }
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (matrix.get(x, y)) pixels[y * width + x] = dark
            }
        }
        // Simulate the dark Blaze badge placed in the center (worst-case
        // occlusion; the actual logo adds yellow pixels back inside it).
        val cx = width / 2f
        val cy = height / 2f
        val radius = width * 0.105f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                if (sqrt(dx * dx + dy * dy) <= radius) {
                    pixels[y * width + x] = dark
                }
            }
        }
        val source = RGBLuminanceSource(width, height, pixels)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val result = QRCodeReader().decode(
            bitmap,
            mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
        )
        assertEquals(payload, result.text)
        assertNotNull(TransferProtocol.parseQr(result.text))
    }
}
