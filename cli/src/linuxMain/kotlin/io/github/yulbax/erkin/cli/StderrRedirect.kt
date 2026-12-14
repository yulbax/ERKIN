package io.github.yulbax.erkin.cli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.files.Path
import platform.posix.O_APPEND
import platform.posix.O_CLOEXEC
import platform.posix.O_CREAT
import platform.posix.O_WRONLY
import platform.posix.STDERR_FILENO
import platform.posix.dup
import platform.posix.dup2
import platform.posix.open

@OptIn(ExperimentalForeignApi::class)
class StderrRedirect private constructor(private val saved: Int) : AutoCloseable {
    override fun close() {
        if (saved < 0) return
        dup2(saved, STDERR_FILENO)
        platform.posix.close(saved)
    }

    companion object {
        private const val FILE_MODE = 0x180u

        fun to(path: Path): StderrRedirect {
            val file = open(path.toString(), O_WRONLY or O_CREAT or O_APPEND or O_CLOEXEC, FILE_MODE)
            if (file < 0) return StderrRedirect(-1)
            val saved = dup(STDERR_FILENO)
            dup2(file, STDERR_FILENO)
            platform.posix.close(file)
            return StderrRedirect(saved)
        }
    }
}
