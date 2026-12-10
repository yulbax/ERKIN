package io.github.yulbax.erkin.vpn.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.INADDR_LOOPBACK
import platform.posix.SOCK_STREAM
import platform.posix.bind
import platform.posix.close
import platform.posix.getsockname
import platform.posix.htonl
import platform.posix.ntohs
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar

@OptIn(ExperimentalForeignApi::class)
actual fun freeLoopbackPort(): Int = memScoped {
    val fd = socket(AF_INET, SOCK_STREAM, 0)
    check(fd >= 0) { "socket failed" }
    try {
        val address = alloc<sockaddr_in>().apply {
            sin_family = AF_INET.convert()
            sin_port = 0u
            sin_addr.s_addr = htonl(INADDR_LOOPBACK.convert())
        }
        val length = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().convert() }
        check(bind(fd, address.ptr.reinterpret(), length.value) == 0) { "bind failed" }
        check(getsockname(fd, address.ptr.reinterpret(), length.ptr) == 0) { "getsockname failed" }
        ntohs(address.sin_port).toInt()
    } finally {
        close(fd)
    }
}
