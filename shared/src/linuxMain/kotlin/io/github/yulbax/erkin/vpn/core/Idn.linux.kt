package io.github.yulbax.erkin.vpn.core

internal actual fun idnToAscii(domain: String): String {
    require(domain.all { it.code < 0x80 }) { "non-ASCII domains are not supported here" }
    return domain
}

internal actual fun idnToUnicode(domain: String): String = domain
