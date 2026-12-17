package io.github.yulbax.erkin.cli.tui

import io.github.yulbax.erkin.data.ConnectionType
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv

data class Theme(
    val surface: UInt,
    val surfaceContainer: UInt,
    val surfaceContainerHigh: UInt,
    val surfaceContainerHighest: UInt,
    val onSurface: UInt,
    val onSurfaceVariant: UInt,
    val outline: UInt,
    val outlineVariant: UInt,
    val primary: UInt,
    val onPrimary: UInt,
    val primaryContainer: UInt,
    val onPrimaryContainer: UInt,
    val secondaryContainer: UInt,
    val onSecondaryContainer: UInt,
    val error: UInt,
    val warning: UInt,
    val statusBlocks: List<UInt>
) {
    fun accent(type: ConnectionType): UInt? = when (type) {
        ConnectionType.BLOCK -> BLOCK
        ConnectionType.BYEDPI -> BYEDPI
        ConnectionType.VPN -> VPN
        ConnectionType.BYPASS, ConnectionType.DIRECT -> null
    }

    companion object {
        private const val VPN = 0x2BAE5Au
        private const val BYEDPI = 0x1FA3CFu
        private const val BLOCK = 0xF2554Du
        private const val LINUX_CONSOLE = "linux"

        val Dark = Theme(
            surface = 0x141218u,
            surfaceContainer = 0x211F26u,
            surfaceContainerHigh = 0x2B2930u,
            surfaceContainerHighest = 0x36343Bu,
            onSurface = 0xE6E0E9u,
            onSurfaceVariant = 0xCAC4D0u,
            outline = 0x938F99u,
            outlineVariant = 0x49454Fu,
            primary = 0xD0BCFFu,
            onPrimary = 0x381E72u,
            primaryContainer = 0x4F378Bu,
            onPrimaryContainer = 0xEADDFFu,
            secondaryContainer = 0x4A4458u,
            onSecondaryContainer = 0xE8DEF8u,
            error = 0xF2B8B5u,
            warning = 0xF9A825u,
            statusBlocks = listOf(0x0E0D12u, 0x1E1C24u, 0x2F2B3Au)
        )

        private val Console = Dark.copy(
            surface = 0x000000u,
            surfaceContainer = 0x000000u,
            surfaceContainerHigh = 0x000000u,
            surfaceContainerHighest = 0x000000u,
            secondaryContainer = 0x0000AAu,
            onSecondaryContainer = 0xFFFFFFu,
            statusBlocks = Dark.statusBlocks.map { 0x000000u }
        )

        @OptIn(ExperimentalForeignApi::class)
        val current: Theme = if (getenv("TERM")?.toKString() == LINUX_CONSOLE) Console else Dark

        fun blend(color: UInt, base: UInt, alpha: Double): UInt {
            fun channel(value: UInt, shift: Int) = ((value shr shift) and 0xFFu).toDouble()
            fun mix(shift: Int) = (channel(color, shift) * alpha + channel(base, shift) * (1 - alpha)).toUInt().coerceAtMost(0xFFu) shl shift
            return mix(16) or mix(8) or mix(0)
        }
    }
}
