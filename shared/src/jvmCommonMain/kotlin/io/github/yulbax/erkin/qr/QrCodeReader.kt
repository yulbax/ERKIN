package io.github.yulbax.erkin.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer

object QrCodeReader {
    const val MAX_SIDE = 2000
    const val MAX_FILE_BYTES = 32L shl 20

    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.ALSO_INVERTED to true,
        DecodeHintType.CHARACTER_SET to Charsets.UTF_8.name()
    )

    fun read(width: Int, height: Int, argb: IntArray): String? {
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, argb)))
        return try {
            MultiFormatReader().decode(bitmap, hints).text?.trim()?.ifEmpty { null }
        } catch (_: ReaderException) {
            null
        }
    }
}
