package io.github.yulbax.erkin.cli.update

import io.github.yulbax.erkin.update.AppVersion
import io.matthewnelson.kmp.process.Process
import io.matthewnelson.kmp.process.Stdio
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.posix.W_OK
import platform.posix.access
import platform.posix.chmod
import platform.posix.chown
import platform.posix.geteuid
import platform.posix.readlink
import platform.posix.rename
import platform.posix.stat

@OptIn(ExperimentalForeignApi::class)
internal sealed class InstalledProgram(protected val dir: Path) {
    protected abstract fun versionCommand(root: Path): List<String>

    protected abstract fun moves(unpacked: Path): List<Pair<Path, Path>>

    abstract fun installedVersion(): AppVersion?

    fun install(archive: Path, version: AppVersion) {
        val staging = Path(dir, STAGING_DIR)
        Tree.delete(staging)
        SystemFileSystem.createDirectories(staging)
        try {
            if (run(listOf(TAR, "-xzf", archive.toString(), "-C", staging.toString())) == null) throw IOException("cannot unpack $archive")
            val unpacked = Path(staging, "$UNPACKED_PREFIX$version")
            val unpackedVersion = versionOf(versionCommand(unpacked))
            if (unpackedVersion != version) throw IOException("the downloaded erkin reports $unpackedVersion instead of $version")
            moves(unpacked).forEach { (from, to) -> replace(from, to) }
        } finally {
            Tree.delete(staging)
        }
    }

    class Plain(private val binary: Path) : InstalledProgram(binary.parent ?: Path("/")) {
        override fun versionCommand(root: Path) = listOf(Path(root, PROGRAM).toString(), VERSION_FLAG)

        override fun moves(unpacked: Path) = listOf(Path(unpacked, PROGRAM) to binary)

        override fun installedVersion(): AppVersion? = versionOf(listOf(binary.toString(), VERSION_FLAG))
    }

    class BundledGlibc(dir: Path) : InstalledProgram(dir) {
        override fun versionCommand(root: Path): List<String> {
            val glibc = Path(root, GLIBC_DIR)
            return listOf(Path(glibc, PROGRAM).toString(), LIBRARY_PATH, glibc.toString(), Path(root, PROGRAM).toString(), VERSION_FLAG)
        }

        override fun moves(unpacked: Path): List<Pair<Path, Path>> {
            val glibc = Path(unpacked, GLIBC_DIR)
            return SystemFileSystem.list(glibc).map { it to Path(dir, it.name) } + (Path(unpacked, PROGRAM) to Path(dir, BUNDLED_BINARY))
        }

        override fun installedVersion(): AppVersion? = versionOf(
            listOf(Path(dir, PROGRAM).toString(), LIBRARY_PATH, dir.toString(), Path(dir, BUNDLED_BINARY).toString(), VERSION_FLAG)
        )
    }

    protected fun replace(from: Path, to: Path) {
        val owner = ownerOf(to) ?: ownerOf(dir) ?: throw IOException("cannot read the owner of $dir")
        if (chmod(from.toString(), modeOf(to) ?: EXECUTABLE_MODE) != 0) throw IOException("cannot set the mode of $from")
        if (geteuid() == ROOT && chown(from.toString(), owner.first, owner.second) != 0) throw IOException("cannot hand $from to its owner")
        if (rename(from.toString(), to.toString()) != 0) throw IOException("cannot replace $to")
    }

    companion object {
        private const val PROGRAM = "erkin"
        private const val BUNDLED_BINARY = "erkin.bin"
        private const val GLIBC_DIR = "glibc"
        private const val STAGING_DIR = ".erkin-update"
        private const val UNPACKED_PREFIX = "erkin-"
        private const val VERSION_FLAG = "--version"
        private const val LIBRARY_PATH = "--library-path"
        private const val TAR = "tar"
        private const val SELF = "/proc/self/exe"
        private const val PATH_MAX = 4096
        private const val EXECUTABLE_MODE = 0x1EDu
        private const val PERMISSION_BITS = 0xFFFu
        private const val ROOT = 0u
        private const val COMMAND_TIMEOUT_MILLIS = 120_000

        fun locate(): InstalledProgram? {
            val exe = self() ?: return null
            val dir = exe.parent ?: return null
            if (access(dir.toString(), W_OK) != 0) return null
            if (geteuid() != ROOT && ownerOf(exe)?.first != geteuid()) return null
            val bundled = exe.name == PROGRAM && SystemFileSystem.exists(Path(dir, BUNDLED_BINARY))
            return if (bundled) BundledGlibc(dir) else Plain(exe)
        }

        private fun self(): Path? = memScoped {
            val buffer = allocArray<ByteVar>(PATH_MAX)
            val length = readlink(SELF, buffer, (PATH_MAX - 1).toULong())
            if (length <= 0) return null
            Path(buffer.readBytes(length.toInt()).decodeToString())
        }

        private fun ownerOf(path: Path): Pair<UInt, UInt>? = memScoped {
            val status = alloc<stat>()
            if (stat(path.toString(), status.ptr) != 0) return null
            status.st_uid to status.st_gid
        }

        private fun modeOf(path: Path): UInt? = memScoped {
            val status = alloc<stat>()
            if (stat(path.toString(), status.ptr) != 0) return null
            status.st_mode and PERMISSION_BITS
        }

        private fun versionOf(command: List<String>): AppVersion? =
            run(command)?.trim()?.removePrefix("$PROGRAM ")?.let(AppVersion::parse)

        private fun run(command: List<String>): String? {
            val output = Process.Builder(command.first())
                .args(command.drop(1))
                .stdin(Stdio.Null)
                .createOutput { timeoutMillis = COMMAND_TIMEOUT_MILLIS }
            return output.stdout.takeIf { output.processInfo.exitCode == 0 && output.processError == null }
        }
    }
}

private object Tree {
    fun delete(path: Path) {
        val metadata = SystemFileSystem.metadataOrNull(path) ?: return
        if (metadata.isDirectory) SystemFileSystem.list(path).forEach(::delete)
        SystemFileSystem.delete(path)
    }
}
