package io.github.yulbax.erkin.util

import java.util.zip.Inflater
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

actual fun inflateZlib(input: ByteArray, offset: Int, maxBytes: Int): ByteArray {
    val inflater = Inflater()
    inflater.setInput(input, offset, input.size - offset)
    val output = Buffer()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    try {
        while (!inflater.finished()) {
            val read = inflater.inflate(buffer)
            if (read == 0 && inflater.needsInput()) break
            output.write(buffer, 0, read)
            require(output.size <= maxBytes) { "payload too large" }
        }
    } finally {
        inflater.end()
    }
    return output.readByteArray()
}
