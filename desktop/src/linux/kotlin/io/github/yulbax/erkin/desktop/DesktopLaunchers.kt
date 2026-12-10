package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.service.HostProcess
import java.io.File

object DesktopLaunchers {
    private const val SYSTEMD = "systemd"
    private const val APP_UNIT_PREFIX = "app-"
    private const val DELETED_SUFFIX = " (deleted)"
    private val LAUNCHERS = setOf(
        "Hyprland", "hyprland", "sway", "river", "niri", "labwc", "wayfire",
        "kwin_wayland", "kwin_x11", "plasmashell", "krunner", "ksmserver",
        "gnome-shell", "xfce4-panel", "xfce4-session", "cinnamon", "mate-panel", "lxqt-panel",
        "rofi", "wofi", "fuzzel", "tofi", "walker", "anyrun", "ulauncher", "albert"
    )

    fun startedByDesktop(parentName: String?, cgroupUnit: String?): Boolean = when (parentName) {
        null -> false
        in LAUNCHERS -> true
        SYSTEMD -> cgroupUnit?.startsWith(APP_UNIT_PREFIX) == true
        else -> false
    }

    fun running(processes: List<HostProcess>): List<RunningProcess> {
        val byPid = processes.associateBy { it.pid }
        return processes.mapNotNull { process ->
            val exe = process.exe ?: return@mapNotNull null
            RunningProcess(
                executable = ProcessInstalledApps.executableOf(exe),
                isProgram = process.flatpak != null || startedByDesktop(byPid[process.parent]?.name, process.unit),
                owner = process.owner?.removeSuffix(DELETED_SUFFIX),
                flatpak = process.flatpak
            )
        }
    }
}
