package io.github.yulbax.erkin.data.profile

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString

object DeviceIdentityFiles {
    private const val FILE_NAME = "device-id"
    private const val OVERRIDE_FILE_NAME = "device-id-override"

    fun source(dir: Path, os: String, osVersion: String, model: String): DeviceIdentitySource = DeviceIdentitySource(
        DeviceIdentity(hwid = hwid(Path(dir, FILE_NAME)), os = os, osVersion = osVersion, model = model),
        FileHwidStore(Path(dir, OVERRIDE_FILE_NAME))
    )

    private fun hwid(file: Path): String =
        readText(file)?.takeIf(DeviceIdentity::isValidHwid)
            ?: DeviceIdentity.randomHwid().also { id -> runCatching { writeText(file, id) } }

    private fun readText(file: Path): String? =
        runCatching { SystemFileSystem.source(file).buffered().use { it.readString() }.trim() }.getOrNull()

    private fun writeText(file: Path, text: String) = SystemFileSystem.sink(file).buffered().use { it.writeString(text) }

    private class FileHwidStore(private val file: Path) : HwidStore {
        override fun read(): String? = readText(file)

        override fun write(hwid: String?) {
            runCatching { if (hwid == null) SystemFileSystem.delete(file, mustExist = false) else writeText(file, hwid) }
        }
    }
}
