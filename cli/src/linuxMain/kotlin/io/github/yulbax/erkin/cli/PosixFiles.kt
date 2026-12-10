package io.github.yulbax.erkin.cli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.io.files.Path
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.stat

@OptIn(ExperimentalForeignApi::class)
object PosixFiles {
    fun modifiedAt(path: Path): Long? = memScoped {
        val status = alloc<stat>()
        if (stat(path.toString(), status.ptr) != 0) return null
        if (status.st_mode.toInt() and S_IFMT != S_IFREG) return null
        status.st_mtim.tv_sec * MILLIS_PER_SECOND + status.st_mtim.tv_nsec / NANOS_PER_MILLI
    }

    private const val MILLIS_PER_SECOND = 1_000L
    private const val NANOS_PER_MILLI = 1_000_000L
}
