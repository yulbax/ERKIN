package io.github.yulbax.erkin.util

import io.ktor.http.URLBuilder

fun absoluteUrl(value: String): URLBuilder? =
    runCatching { URLBuilder(value) }.getOrNull()?.takeIf { it.protocolOrNull != null }

val URLBuilder.scheme: String get() = protocol.name.lowercase()
