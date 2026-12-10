package io.github.yulbax.erkin.vpn.core

import java.net.IDN

internal actual fun idnToAscii(domain: String): String = IDN.toASCII(domain, IDN.ALLOW_UNASSIGNED)

internal actual fun idnToUnicode(domain: String): String = IDN.toUnicode(domain)
