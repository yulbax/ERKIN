package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.data.DataFiles
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.io.files.Path
import platform.posix.F_SETLK
import platform.posix.F_WRLCK
import platform.posix.O_CLOEXEC
import platform.posix.O_CREAT
import platform.posix.O_WRONLY
import platform.posix.SEEK_SET
import platform.posix.close
import platform.posix.fcntl
import platform.posix.flock
import platform.posix.open

enum class InstanceClaim {
    OWNED,
    HELD,
    UNAVAILABLE
}

@OptIn(ExperimentalForeignApi::class)
object InstanceLock {
    private const val MODE = 420

    fun claim(dataDir: String): InstanceClaim = memScoped {
        val fd = open(Path(dataDir, DataFiles.INSTANCE_LOCK).toString(), O_CREAT or O_WRONLY or O_CLOEXEC, MODE)
        if (fd < 0) return InstanceClaim.UNAVAILABLE
        val lock = alloc<flock>().apply {
            l_type = F_WRLCK.convert()
            l_whence = SEEK_SET.convert()
            l_start = 0
            l_len = 0
        }
        if (fcntl(fd, F_SETLK, lock.ptr) == 0) return InstanceClaim.OWNED
        close(fd)
        InstanceClaim.HELD
    }
}
