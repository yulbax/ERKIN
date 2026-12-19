package io.github.yulbax.erkin.qr

import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

object QrCodeWriter {
    private val hints = mapOf(EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name())

    fun encode(text: String): QrMatrix? = try {
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, hints).matrix
        val size = matrix.width
        QrMatrix(size, BooleanArray(size * size) { index -> matrix[index % size, index / size].toInt() == 1 })
    } catch (_: WriterException) {
        null
    }
}
