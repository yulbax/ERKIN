package io.github.yulbax.erkin.util

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readBuffer

import kotlinx.io.Buffer
import kotlinx.io.Source
import kotlinx.io.readByteArray

fun Source.readBounded(maxBytes: Long): ByteArray {
    val output = Buffer()
    while (readAtMostTo(output, READ_CHUNK) != -1L) {
        require(output.size <= maxBytes) { "Data exceeds ${maxBytes / 1024 / 1024} MB" }
    }
    return output.readByteArray()
}

suspend fun HttpResponse.readBounded(maxBytes: Long): ByteArray =
    bodyAsChannel().readBuffer(maxBytes + 1).use { it.readBounded(maxBytes) }

private const val READ_CHUNK = 8192L
