package io.github.yulbax.erkin.vpn.core

import org.kotlincrypto.random.CryptoRand

expect fun freeLoopbackPort(): Int

fun randomToken(): String = CryptoRand.Default.nextBytes(ByteArray(TOKEN_BYTES)).toHexString()

private const val TOKEN_BYTES = 12
