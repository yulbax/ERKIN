package io.github.yulbax.erkin.vpn.core

internal expect fun idnToAscii(domain: String): String

internal expect fun idnToUnicode(domain: String): String
