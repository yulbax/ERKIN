package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.data.profile.DeviceIdentityFiles
import io.github.yulbax.erkin.data.profile.DeviceIdentitySource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.io.files.Path
import platform.posix.uname
import platform.posix.utsname

@OptIn(ExperimentalForeignApi::class)
object HostIdentity {
    private const val OS = "Linux"

    fun source(dataDir: Path): DeviceIdentitySource = DeviceIdentityFiles.source(dataDir, OS, kernelRelease(), OS)

    private fun kernelRelease(): String = memScoped {
        val name = alloc<utsname>()
        if (uname(name.ptr) == 0) name.release.toKString() else ""
    }
}
