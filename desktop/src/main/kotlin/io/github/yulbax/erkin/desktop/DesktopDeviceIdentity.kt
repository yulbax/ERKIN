package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.profile.DeviceIdentity
import io.github.yulbax.erkin.data.profile.DeviceIdentitySource
import io.github.yulbax.erkin.data.profile.HwidStore
import java.io.File
import java.util.UUID

object DesktopDeviceIdentity {
    const val FILE_NAME = "device-id"
    const val OVERRIDE_FILE_NAME = "device-id-override"

    fun source(osName: String): DeviceIdentitySource =
        DeviceIdentitySource(load(osName), FileHwidStore(File(DesktopPaths.dataDir, OVERRIDE_FILE_NAME)))

    private fun load(osName: String): DeviceIdentity = DeviceIdentity(
        hwid = hwid(File(DesktopPaths.dataDir, FILE_NAME)),
        os = osName,
        osVersion = System.getProperty("os.version").orEmpty(),
        model = System.getProperty("os.name").orEmpty()
    )

    private fun hwid(file: File): String =
        runCatching { file.readText().trim() }.getOrNull()?.takeIf(DeviceIdentity::isValidHwid)
            ?: UUID.randomUUID().toString().also { id -> runCatching { file.writeText(id) } }

    private class FileHwidStore(private val file: File) : HwidStore {
        override fun read(): String? = runCatching { file.readText().trim() }.getOrNull()

        override fun write(hwid: String?) {
            runCatching { if (hwid == null) file.delete() else file.writeText(hwid) }
        }
    }
}
