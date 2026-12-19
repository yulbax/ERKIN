package io.github.yulbax.erkin.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodeReaderTest {
    private val link = "vless://uuid@a.example:443?security=reality&sni=example.com&fp=chrome&pbk=key&type=tcp#Сервер 1"

    @Test
    fun readsALinkWithItsUtf8Name() {
        val (size, pixels) = render(link, dark = BLACK, light = WHITE)
        assertEquals(link, QrCodeReader.read(size, size, pixels))
    }

    @Test
    fun readsALightCodeOnADarkBackground() {
        val (size, pixels) = render(link, dark = WHITE, light = BLACK)
        assertEquals(link, QrCodeReader.read(size, size, pixels))
    }

    @Test
    fun findsNothingInAnImageWithoutACode() {
        assertNull(QrCodeReader.read(200, 200, IntArray(200 * 200) { WHITE }))
    }

    private fun render(text: String, dark: Int, light: Int): Pair<Int, IntArray> {
        val size = 400
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        return size to IntArray(size * size) { index -> if (matrix[index % size, index / size]) dark else light }
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
