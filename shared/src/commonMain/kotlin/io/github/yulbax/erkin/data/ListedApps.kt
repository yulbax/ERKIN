package io.github.yulbax.erkin.data

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

interface ProgramIds {
    fun stableId(path: String): String

    fun isStableId(id: String): Boolean

    object Paths : ProgramIds {
        private val FLATPAK_LAUNCHER = Regex("^/.*/flatpak/app/([^/]+)/[^/]+/[^/]+/[^/]+/export/bin/[^/]+$")

        override fun stableId(path: String): String =
            FLATPAK_LAUNCHER.find(path)?.groupValues?.get(1) ?: SnapApps.idByPath(path) ?: path

        override fun isStableId(id: String): Boolean = false
    }
}

object ListedApps {
    const val DELETED_SUFFIX = " (deleted)"

    fun keyOf(id: String, path: String?, ids: ProgramIds): String = ids.stableId(path ?: id).lowercase()

    fun of(
        running: List<InstalledApp>,
        saved: List<App>,
        catalog: List<InstalledApp>,
        newApps: ConnectionType,
        ids: ProgramIds,
        isOwn: (String) -> Boolean,
        inherits: Boolean = false
    ): List<InstalledApp> {
        fun keyOf(id: String, path: String?) = keyOf(id, path, ids)
        fun App.isOwnApp() = isOwn(packageName) || path?.let(isOwn) == true
        val entries = catalog.filterNot { isOwn(it.packageName) }.groupBy { it.packageName.lowercase() }.values.map { same -> same.minBy { it.name.length } }
        val catalogByKey = entries.associateBy { it.packageName.lowercase() }
        val ownChannel = saved.filter { it.channel.isOwn(newApps, inherits) }.mapTo(HashSet()) { it.packageName }
        val runningIds = running.mapTo(HashSet()) { it.packageName }
        val removed = removed(saved, runningIds, ids).toSet()
        val shownRunning = running.filter { !it.isSystemApp || it.packageName in ownChannel }
        val runningKeys = shownRunning.mapTo(HashSet()) { keyOf(it.packageName, it.path) }
        val shownSaved = saved
            .filter { app ->
                app.packageName !in runningIds && app.packageName !in removed && !app.isOwnApp() && !SnapApps.isRunner(app.path ?: app.packageName) &&
                    (app.packageName in ownChannel || keyOf(app.packageName, app.path) in catalogByKey)
            }
            .sortedWith(compareBy({ it.packageName !in ownChannel }, { it.packageName != it.path }))
            .distinctBy { keyOf(it.packageName, it.path) }
            .filterNot { keyOf(it.packageName, it.path) in runningKeys }
            .map(::listedOf)
        val shown = shownRunning + shownSaved
        val shownKeys = shown.mapTo(HashSet()) { keyOf(it.packageName, it.path) }
        val unlisted = entries.filter { it.packageName.lowercase() !in shownKeys }
        return (shown.map { app ->
            val entry = catalogByKey[keyOf(app.packageName, app.path)]
            app.copy(name = entry?.name ?: app.name, path = entry?.path ?: app.path, isSystemApp = false, isLaunchable = true)
        } + unlisted).sortedBy { it.name.lowercase() }
    }

    fun removed(saved: List<App>, runningIds: Set<String>, ids: ProgramIds): List<String> =
        saved.filter { app ->
            app.packageName !in runningIds && !ids.isStableId(app.packageName) && when (val path = app.path) {
                null -> app.packageName.endsWith(DELETED_SUFFIX)
                else -> isRemoved(Path(path))
            }
        }.map { it.packageName }

    private fun listedOf(app: App): InstalledApp {
        val path = app.path ?: app.packageName.takeIf(::isExecutablePath)
        val name = app.name.takeUnless { it.isBlank() || it == path } ?: executableName(app.packageName)
        return InstalledApp(app.packageName, name, isSystemApp = false, isLaunchable = true, path = path)
    }

    private fun isRemoved(file: Path): Boolean {
        if (SystemFileSystem.exists(file)) return false
        val existing = generateSequence(file.parent) { it.parent }.firstOrNull { SystemFileSystem.exists(it) } ?: return false
        return existing.parent == null || runCatching { SystemFileSystem.list(existing).isNotEmpty() }.getOrDefault(false)
    }
}
