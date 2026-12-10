package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.data.profile.DeviceIdentity
import io.github.yulbax.erkin.data.profile.DeviceIdentitySource
import io.github.yulbax.erkin.data.profile.HwidStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import org.kotlincrypto.hash.sha2.SHA256
import platform.posix.getenv
import platform.posix.uname
import platform.posix.utsname
import kotlin.uuid.Uuid

@OptIn(ExperimentalForeignApi::class)
object HostIdentity {
    private const val OS = "Linux"
    private const val DEFAULT_LANGUAGE = "en"
    private val MACHINE_ID = Path("/etc/machine-id")

    fun source(): DeviceIdentitySource = DeviceIdentitySource(
        DeviceIdentity(hwid = hwid(), os = OS, osVersion = kernelRelease(), model = OS),
        MemoryHwidStore()
    )

    fun language(): String =
        getenv("LANG")?.toKString()?.substringBefore('_')?.substringBefore('.')?.takeIf { it.length == 2 } ?: DEFAULT_LANGUAGE

    private fun hwid(): String {
        val machineId = runCatching { SystemFileSystem.source(MACHINE_ID).buffered().use { it.readString() }.trim() }.getOrNull()
        if (machineId.isNullOrEmpty()) return DeviceIdentity.randomHwid()
        val digest = SHA256().digest("erkin:$machineId".encodeToByteArray())
        return Uuid.fromByteArray(digest.copyOf(Uuid.SIZE_BYTES)).toString()
    }

    private fun kernelRelease(): String = memScoped {
        val name = alloc<utsname>()
        if (uname(name.ptr) == 0) name.release.toKString() else ""
    }

    private class MemoryHwidStore : HwidStore {
        private var hwid: String? = null

        override fun read(): String? = hwid

        override fun write(hwid: String?) {
            this.hwid = hwid
        }
    }
}
