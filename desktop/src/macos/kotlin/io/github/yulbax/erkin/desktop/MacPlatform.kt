package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.DataFiles
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.mihomo.DesktopOs
import java.awt.RenderingHints
import java.awt.Window
import java.awt.image.BufferedImage
import java.io.File
import javax.swing.ImageIcon
import javax.swing.filechooser.FileSystemView

object MacSystem : DesktopSystem {
    override val desktopOs: DesktopOs = DesktopOs.MACOS
    override val deviceOsName: String = "macOS"
    override val newAppsChannel: ConnectionType = ConnectionType.VPN
    override val ciadpiUnsupportedOptions: Set<String> = setOf("-S", "--md5sig", "-Y", "--drop-sack", "-E", "--transparent")
    override val installedServiceSocket: File = File("/Library/Application Support/ERKIN Service/erkin.sock")
    override val sandboxApp: String? = null

    override fun executableName(base: String): String = base

    override fun instanceSocket(dataDir: File): File = File(dataDir, DataFiles.INSTANCE_SOCKET)

    override fun userDataDir(windowsName: String, unixName: String): File =
        File(System.getProperty("user.home"), "Library/Application Support/$windowsName")

    override fun sandboxDataDir(unixName: String): File? = null
}

object MacServiceHost : ServiceHost {
    private const val TAG = "DesktopService"
    private const val INSTALL_PROMPT = "ERKIN needs to install its background VPN service."

    override val sandboxProtectSocket: File? = null

    override val serviceCommand: List<String> = listOf(DesktopPaths.serviceBinary.absolutePath)

    override fun startInstalled(log: AppLog): Boolean {
        log.i(TAG, "installing the ERKIN service")
        val command = "${quoteForShell(DesktopPaths.serviceBinary.absolutePath)} install"
        val script = "do shell script \"${quoteForAppleScript(command)}\" with prompt \"$INSTALL_PROMPT\" with administrator privileges"
        val process = ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        val exit = process.waitFor()
        if (exit != 0) log.w(TAG, "the service installer exited with $exit: $output")
        return exit == 0
    }

    private fun quoteForShell(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun quoteForAppleScript(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")
}

object MacTrayHost : TrayHost {
    override val isAvailable: Boolean = true
}

object MacWindowChrome : WindowChrome {
    override fun roundCorners(window: Window) = Unit

    override fun limitWidth(window: Window, maxWidth: Int) = Unit
}

object MacFileShell : FileShell {
    override val executableIcon: ((path: String, size: Int) -> BufferedImage?)? = ::icon

    override val revealInFolder: ((path: String) -> Unit)? = { path -> ProcessBuilder("open", "-R", path).start() }

    private fun icon(path: String, size: Int): BufferedImage? {
        val file = File(path).takeIf { it.exists() } ?: return null
        val icon = runCatching { FileSystemView.getFileSystemView().getSystemIcon(file, size, size) }.getOrNull() ?: return null
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            if (icon is ImageIcon) graphics.drawImage(icon.image, 0, 0, size, size, null)
            else icon.paintIcon(null, graphics, (size - icon.iconWidth) / 2, (size - icon.iconHeight) / 2)
        } finally {
            graphics.dispose()
        }
        return image
    }
}
