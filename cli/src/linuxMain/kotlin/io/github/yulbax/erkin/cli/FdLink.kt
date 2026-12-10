package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.service.ServiceLink
import kotlin.concurrent.AtomicInt
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.RawSource
import kotlinx.io.Source
import kotlinx.io.buffered
import platform.posix.EINTR
import platform.posix.SHUT_RDWR
import platform.posix.close
import platform.posix.errno
import platform.posix.read
import platform.posix.shutdown
import platform.posix.write

@OptIn(ExperimentalForeignApi::class)
class FdLink(private val fd: Int) : ServiceLink {
    private val closed = AtomicInt(0)

    override val incoming: Source = FdSource(fd).buffered()

    override fun send(bytes: ByteArray) {
        var sent = 0
        bytes.usePinned { pinned ->
            while (sent < bytes.size) {
                val written = write(fd, pinned.addressOf(sent), (bytes.size - sent).convert()).toInt()
                if (written < 0 && errno == EINTR) continue
                if (written <= 0) throw IOException("write failed (errno $errno)")
                sent += written
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(0, 1)) return
        shutdown(fd, SHUT_RDWR)
        close(fd)
    }

    private class FdSource(private val fd: Int) : RawSource {
        private val chunk = ByteArray(CHUNK)

        override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
            val wanted = minOf(byteCount, CHUNK.toLong()).toInt()
            val read = chunk.usePinned { read(fd, it.addressOf(0), wanted.convert()).toInt() }
            return when {
                read > 0 -> { sink.write(chunk, 0, read); read.toLong() }
                read == 0 -> -1L
                errno == EINTR -> 0L
                else -> -1L
            }
        }

        override fun close() = Unit
    }

    private companion object {
        const val CHUNK = 8192
    }
}
