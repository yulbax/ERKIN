package io.github.yulbax.erkin.vpn.core

import java.net.InetAddress
import java.net.ServerSocket

actual fun freeLoopbackPort(): Int =
    ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
