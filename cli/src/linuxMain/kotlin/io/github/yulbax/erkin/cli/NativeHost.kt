package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.data.HostFiles
import io.github.yulbax.erkin.data.SnapApps
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.X_OK
import platform.posix.access
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.free
import platform.posix.geteuid
import platform.posix.getenv
import platform.posix.getpwnam
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.realpath
import platform.posix.stat

@OptIn(ExperimentalForeignApi::class)
object NativeHost : HostFiles {
    private const val SELF = "."
    private const val PARENT = ".."
    private const val NANOS_PER_SECOND = 1_000_000_000L
    private const val SYSTEM_FLATPAK_EXPORTS = "/var/lib/flatpak/exports/share"
    private val DEFAULT_DATA_DIRS = listOf("/usr/local/share", "/usr/share")

    private val invoker: String? = getenv("SUDO_USER")?.toKString()?.ifBlank { null }?.takeIf { geteuid() == 0u }

    override val home: String = invoker?.let { name -> getpwnam(name)?.pointed?.pw_dir?.toKString() } ?: env("HOME").orEmpty()

    override val dataHome: String = env("XDG_DATA_HOME")?.takeIf { invoker == null } ?: "$home/.local/share"

    override val dataDirs: List<String> = (env("XDG_DATA_DIRS")?.takeIf { invoker == null }?.split(':')
        ?: (listOf("$dataHome/flatpak/exports/share", SYSTEM_FLATPAK_EXPORTS) + DEFAULT_DATA_DIRS)) + SnapApps.DATA_DIR

    override val path: List<String> = env("PATH").orEmpty().split(':').filter { it.isNotEmpty() }

    override fun entries(dir: String): List<String> {
        val handle = opendir(dir) ?: return emptyList()
        try {
            return buildList {
                while (true) {
                    val entry = readdir(handle) ?: break
                    val name = entry.pointed.d_name.toKString()
                    if (name != SELF && name != PARENT) add(name)
                }
            }
        } finally {
            closedir(handle)
        }
    }

    override fun read(path: String, limit: Int): String? {
        val size = sizeOf(path) ?: return null
        val file = fopen(path, "rb") ?: return null
        try {
            val buffer = ByteArray(minOf(size, limit.toLong()).toInt())
            if (buffer.isEmpty()) return ""
            val count = buffer.usePinned { fread(it.addressOf(0), 1u, buffer.size.toULong(), file) }
            return buffer.decodeToString(0, count.toInt())
        } finally {
            fclose(file)
        }
    }

    override fun changedAt(dir: String): Long? = memScoped {
        val info = alloc<stat>()
        if (stat(dir, info.ptr) != 0 || (info.st_mode.toInt() and S_IFMT) != S_IFDIR) null
        else info.st_mtim.tv_sec * NANOS_PER_SECOND + info.st_mtim.tv_nsec
    }

    override fun realPath(path: String): String? {
        val resolved = realpath(path, null) ?: return null
        return try { resolved.toKString() } finally { free(resolved) }
    }

    override fun isFile(path: String): Boolean = sizeOf(path) != null

    override fun isProgram(path: String): Boolean = realPath(path)?.let { isFile(it) && access(it, X_OK) == 0 } == true

    private fun sizeOf(path: String): Long? = memScoped {
        val info = alloc<stat>()
        if (stat(path, info.ptr) != 0 || (info.st_mode.toInt() and S_IFMT) != S_IFREG) null else info.st_size
    }

    private fun env(name: String): String? = getenv(name)?.toKString()?.ifBlank { null }
}
