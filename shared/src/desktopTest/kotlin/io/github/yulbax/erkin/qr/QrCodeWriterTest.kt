package io.github.yulbax.erkin.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodeWriterTest {
    @Test
    fun writesACodeTheReaderReadsBack() {
        val link = "vless://uuid@a.example:443?security=reality&sni=example.com&fp=chrome&pbk=key&type=tcp#Сервер 1"
        val matrix = QrCodeWriter.encode(link)!!
        val scale = 6
        val quiet = 4
        val side = (matrix.size + 2 * quiet) * scale
        val pixels = IntArray(side * side) { index ->
            val x = index % side / scale - quiet
            val y = index / side / scale - quiet
            if (matrix[x, y]) BLACK else WHITE
        }
        assertEquals(link, QrCodeReader.read(side, side, pixels))
    }

    @Test
    fun refusesTextTooLongForOneCode() {
        assertNull(QrCodeWriter.encode("x".repeat(5000)))
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
