package io.github.yulbax.erkin.cli.tui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.fputs
import platform.posix.fread
import platform.posix.getenv
import platform.posix.pclose
import platform.posix.popen

@OptIn(ExperimentalForeignApi::class)
internal object Clipboard {
    private const val CHUNK = 64 * 1024
    private const val LIMIT = 1024 * 1024

    private enum class Reader(val display: String, val command: String) {
        WAYLAND("WAYLAND_DISPLAY", "wl-paste --no-newline 2>/dev/null"),
        XCLIP("DISPLAY", "xclip -o -selection clipboard 2>/dev/null"),
        XSEL("DISPLAY", "xsel --clipboard --output 2>/dev/null")
    }

    private enum class Writer(val display: String, val command: String) {
        WAYLAND("WAYLAND_DISPLAY", "wl-copy >/dev/null 2>&1"),
        XCLIP("DISPLAY", "xclip -i -selection clipboard >/dev/null 2>&1"),
        XSEL("DISPLAY", "xsel --clipboard --input >/dev/null 2>&1")
    }

    fun read(): String? = Reader.entries
        .filter { available(it.display) }
        .firstNotNullOfOrNull { run(it.command) }

    var terminal: ((String) -> Boolean)? = null

    fun write(text: String): Boolean = Writer.entries
        .filter { available(it.display) }
        .any { send(it.command, text) } || terminal?.invoke(text) == true

    private fun available(display: String) = getenv(display)?.toKString()?.isNotBlank() == true

    private fun send(command: String, text: String): Boolean {
        val pipe = popen(command, "w") ?: return false
        val written = fputs(text, pipe) >= 0
        return pclose(pipe) == 0 && written
    }

    private fun run(command: String): String? {
        val pipe = popen(command, "r") ?: return null
        val bytes = mutableListOf<ByteArray>()
        var total = 0
        val chunk = ByteArray(CHUNK)
        while (total < LIMIT) {
            val count = chunk.usePinned { fread(it.addressOf(0), 1u, CHUNK.toULong(), pipe) }.toInt()
            if (count <= 0) break
            bytes += chunk.copyOf(count)
            total += count
        }
        val status = pclose(pipe)
        if (status != 0 || total == 0) return null
        return bytes.fold(ByteArray(0)) { all, part -> all + part }.decodeToString()
    }
}
