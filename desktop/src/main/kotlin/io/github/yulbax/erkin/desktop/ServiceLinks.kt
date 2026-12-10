package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.service.ServiceLink
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import kotlinx.io.Source
import kotlinx.io.asSource
import kotlinx.io.buffered

class UnixSocketLink(socket: File) : ServiceLink {
    private val channel: SocketChannel = SocketChannel.open(StandardProtocolFamily.UNIX).apply {
        try {
            connect(UnixDomainSocketAddress.of(socket.toPath()))
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    override val incoming: Source = Channels.newInputStream(channel).asSource().buffered()

    override fun send(bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) channel.write(buffer)
    }

    override fun close() = channel.close()
}

class ProcessLink(process: Process) : ServiceLink {
    private val output = process.outputStream

    override val incoming: Source = process.inputStream.asSource().buffered()

    override fun send(bytes: ByteArray) {
        output.write(bytes)
        output.flush()
    }

    override fun close() = output.close()
}
