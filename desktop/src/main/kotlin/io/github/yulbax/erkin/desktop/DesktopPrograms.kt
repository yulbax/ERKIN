package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.HostPrograms
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.ui.platform.DesktopAppIcons
import java.io.File

data class CatalogProgram(val name: String, val id: String, val path: String?, val icon: File? = null) {
    fun asInstalledApp() = InstalledApp(id, name, isSystemApp = false, isLaunchable = true, path = path)

    companion object {
        fun executable(name: String, executable: File, icon: File? = null, id: String = executable.path) =
            CatalogProgram(name, id, executable.path, icon)

        fun packaged(name: String, app: String, icon: File? = null) = CatalogProgram(name, app, null, icon)
    }
}

interface DesktopPrograms : HostPrograms {
    fun programs(): List<CatalogProgram>

    override fun catalog(): List<InstalledApp> = programs().map { program ->
        program.icon?.let { DesktopAppIcons.remember(program.path ?: program.id, it) }
        program.asInstalledApp()
    }
}
