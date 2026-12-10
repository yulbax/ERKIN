package io.github.yulbax.erkin.cli

import erkincore.erkinServe
import io.github.yulbax.erkin.service.ServiceClient
import io.github.yulbax.erkin.service.ServiceConnector
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.core
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix.AF_UNIX
import platform.posix.SOCK_CLOEXEC
import platform.posix.SOCK_STREAM
import platform.posix.close
import platform.posix.errno
import platform.posix.free
import platform.posix.socketpair

@OptIn(ExperimentalForeignApi::class)
class CoreService(workDir: String, log: AppLog) : ServiceConnector, AutoCloseable {
    val protectPath: String = "$workDir/$PROTECT_SOCKET"
    private val client: ServiceClient
    private val hello: ServiceClient.Hello

    init {
        val (ours, theirs) = memScoped {
            val fds = allocArray<IntVar>(2)
            check(socketpair(AF_UNIX, SOCK_STREAM or SOCK_CLOEXEC, 0, fds) == 0) { "socketpair failed (errno $errno)" }
            fds[0] to fds[1]
        }
        memScoped { erkinServe(theirs, workDir.cstr.ptr, protectPath.cstr.ptr) }?.let { failure ->
            val message = failure.toKString()
            free(failure)
            close(ours)
            close(theirs)
            throw IllegalStateException(message)
        }
        client = ServiceClient(FdLink(ours)) { level, message -> log.core(level, message) }
        hello = client.hello()
        runCatching { client.subscribeLog() }.onFailure { log.w(TAG, "the core does not stream its log", it) }
    }

    override fun connect(): ServiceClient = client

    override fun control(): ServiceClient = client

    override fun running(): ServiceClient? = client.takeIf { it.isOpen }

    override fun peek(): ServiceClient.Hello = hello

    override fun close() = client.close()

    private companion object {
        const val TAG = "CoreService"
        const val PROTECT_SOCKET = "protect.sock"
    }
}
