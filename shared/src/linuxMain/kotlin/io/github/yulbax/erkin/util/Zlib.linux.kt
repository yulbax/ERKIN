package io.github.yulbax.erkin.util

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit_
import platform.zlib.z_stream

private const val CHUNK = 8192

@OptIn(ExperimentalForeignApi::class)
actual fun inflateZlib(input: ByteArray, offset: Int, maxBytes: Int): ByteArray = memScoped {
    require(offset < input.size) { "no compressed data" }
    val stream = alloc<z_stream>()
    check(inflateInit_(stream.ptr, ZLIB_VERSION, sizeOf<z_stream>().convert()) == Z_OK) { "zlib init failed" }
    val output = Buffer()
    val chunk = ByteArray(CHUNK)
    try {
        input.usePinned { source ->
            chunk.usePinned { target ->
                stream.next_in = source.addressOf(offset).reinterpret()
                stream.avail_in = (input.size - offset).convert()
                while (true) {
                    stream.next_out = target.addressOf(0).reinterpret()
                    stream.avail_out = CHUNK.convert()
                    val status = inflate(stream.ptr, Z_NO_FLUSH)
                    output.write(chunk, 0, CHUNK - stream.avail_out.toInt())
                    require(output.size <= maxBytes) { "payload too large" }
                    when (status) {
                        Z_OK -> Unit
                        Z_STREAM_END, Z_BUF_ERROR -> break
                        else -> throw IllegalArgumentException("corrupt compressed data ($status)")
                    }
                }
            }
        }
    } finally {
        inflateEnd(stream.ptr)
    }
    output.readByteArray()
}
