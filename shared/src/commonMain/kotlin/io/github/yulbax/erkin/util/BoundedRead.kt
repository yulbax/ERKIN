package io.github.yulbax.erkin.util

import kotlinx.io.Buffer
import kotlinx.io.Source
import kotlinx.io.readByteArray

fun Source.readBounded(maxBytes: Long): ByteArray {
    val output = Buffer()
    while (readAtMostTo(output, DEFAULT_BUFFER_SIZE.toLong()) != -1L) {
        require(output.size <= maxBytes) { "Data exceeds ${maxBytes / 1024 / 1024} MB" }
    }
    return output.readByteArray()
}
