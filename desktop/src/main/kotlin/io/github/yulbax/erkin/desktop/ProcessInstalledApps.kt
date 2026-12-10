package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.InstalledApp
import io.github.yulbax.erkin.data.InstalledAppsSource
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.data.hasOwnChannel
import io.github.yulbax.erkin.data.isExecutablePath
import io.github.yulbax.erkin.service.HostProcess
import io.github.yulbax.erkin.ui.platform.DesktopAppIcons
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

data class AppMerge(val keep: String, val drop: List<String>)

class ProcessInstalledApps(
    private val database: AppDatabase,
    private val own: OwnApp,
    private val scope: CoroutineScope,
    private val hostProcesses: (ruled: List<String>) -> List<HostProcess>,
    private val programs: DesktopPrograms,
    private val newAppsType: suspend () -> ConnectionType
) : InstalledAppsSource {

    private val _installedApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    override val installedApps: StateFlow<List<InstalledApp>> = _installedApps.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    private val refreshMutex = Mutex()
    private var catalog: List<CatalogProgram> = emptyList()
    private var catalogReadAt: TimeMark? = null

    init {
        scope.launch {
            while (true) {
                discoverApps()
                delay(REFRESH_INTERVAL)
            }
        }
    }

    override fun retry() {
        _isLoading.value = true
        scope.launch { discoverApps() }
    }

    override fun refresh() {
        catalogReadAt = null
        scope.launch { discoverApps() }
    }

    private suspend fun discoverApps() = refreshMutex.withLock {
        try {
            val newApps = newAppsType()
            val saved = mergeDuplicates(database.appDao().getAllAppsSnapshot(), newApps)
            val catalog = currentCatalog()
            val ruled = saved.filter { it.hasOwnChannel(newApps) }.map { it.packageName }
            val running = discover(programs.running { hostProcesses(ruled) }, saved, own, programs)
            val savedById = saved.associateBy { it.packageName }
            val started = running.filter { !it.isSystemApp && it.packageName !in savedById }
            if (started.isNotEmpty()) {
                database.appDao().addApps(started.map { App(it.packageName, it.name, isSystemApp = false, connectionType = newApps, path = it.path) })
            }
            _installedApps.value = listed(running, saved, catalog, newApps, own, programs).sortedBy { it.name.lowercase() }
            _error.value = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _error.value = error.message ?: "Failed to list running programs"
        } finally {
            _isLoading.value = false
        }
    }

    private suspend fun mergeDuplicates(saved: List<App>, newApps: ConnectionType): List<App> {
        val merges = duplicates(saved, newApps, programs)
        if (merges.isEmpty()) return saved
        database.transaction {
            merges.forEach { merge ->
                database.routingRuleDao().moveApp(merge.drop, merge.keep)
                database.appDao().deleteApps(merge.drop)
            }
        }
        val dropped = merges.flatMapTo(HashSet()) { it.drop }
        return saved.filterNot { it.packageName in dropped }
    }

    override suspend fun programsMatching(query: String): List<InstalledApp> = withContext(Dispatchers.IO) {
        programs.matching(query)
            .filterNot(own::isOwn)
            .map { path -> InstalledApp(path, executableName(path), isSystemApp = false, isLaunchable = true, path = path) }
    }

    private fun currentCatalog(): List<CatalogProgram> {
        if (catalogReadAt?.let { it.elapsedNow() < CATALOG_INTERVAL } == true) return catalog
        catalog = runCatching { programs.catalog() }.getOrDefault(catalog)
        catalogReadAt = TimeSource.Monotonic.markNow()
        catalog.forEach { program -> program.icon?.let { DesktopAppIcons.remember(program.path ?: program.id, it) } }
        return catalog
    }

    companion object {
        private val REFRESH_INTERVAL = 15_000.milliseconds
        private val CATALOG_INTERVAL = 5.minutes
        private const val DELETED_SUFFIX = " (deleted)"

        fun executableOf(command: String): File = File(command.removeSuffix(DELETED_SUFFIX))

        fun programKey(path: String, programs: DesktopPrograms): String = programs.stableId(path).lowercase()

        fun duplicates(saved: List<App>, newApps: ConnectionType, programs: DesktopPrograms): List<AppMerge> {
            val keepFirst = compareBy<App>({ !it.hasOwnChannel(newApps) }, { !isExecutablePath(it.packageName) }, { it.packageName })
            return saved.filter { it.path != null || isExecutablePath(it.packageName) }
                .groupBy { programKey(it.path ?: it.packageName, programs) }
                .values
                .filter { it.size > 1 }
                .map { same ->
                    val keep = same.minWith(keepFirst)
                    AppMerge(keep.packageName, same.map { it.packageName } - keep.packageName)
                }
        }

        fun listed(
            running: List<InstalledApp>,
            saved: List<App>,
            catalog: List<CatalogProgram>,
            newApps: ConnectionType,
            own: OwnApp,
            programs: DesktopPrograms
        ): List<InstalledApp> {
            fun keyOf(path: String) = programKey(path, programs)
            val entries = catalog.groupBy { it.id.lowercase() }.values.map { same -> same.minBy { it.name.length } }
            val catalogByKey = entries.associateBy { it.id.lowercase() }
            val ownChannel = saved.filter { it.hasOwnChannel(newApps) }.mapTo(HashSet()) { it.packageName }
            val runningIds = running.mapTo(HashSet()) { it.packageName }
            val removed = removedApps(saved, runningIds, programs).toSet()
            fun keyOf(app: App) = keyOf(app.path ?: app.packageName)
            val shown = running.filter { !it.isSystemApp || it.packageName in ownChannel } +
                saved.filter { app ->
                    app.packageName !in runningIds && app.packageName !in removed && !own.isOwn(app.packageName) &&
                        (app.packageName in ownChannel || keyOf(app) in catalogByKey)
                }.map { InstalledApp(it.packageName, it.name, isSystemApp = false, isLaunchable = true, path = it.path) }
            val shownKeys = shown.mapTo(HashSet()) { keyOf(it.path ?: it.packageName) }
            val unlisted = entries
                .filter { it.id.lowercase() !in shownKeys && !own.isOwn(it.id) }
                .map { InstalledApp(it.id, it.name, isSystemApp = false, isLaunchable = true, path = it.path) }
            return shown.map { app ->
                val entry = catalogByKey[keyOf(app.path ?: app.packageName)]
                app.copy(name = entry?.name ?: app.name, path = entry?.path ?: app.path, isSystemApp = false, isLaunchable = true)
            } + unlisted
        }

        fun removedApps(saved: List<App>, runningIds: Set<String>, programs: DesktopPrograms): List<String> =
            saved.filter { app ->
                app.packageName !in runningIds && !programs.isStableId(app.packageName) && when (val path = app.path) {
                    null -> app.packageName.endsWith(DELETED_SUFFIX)
                    else -> isRemoved(File(path))
                }
            }.map { it.packageName }

        private fun isRemoved(file: File): Boolean {
            if (file.exists()) return false
            val existing = generateSequence(file.parentFile) { it.parentFile }.firstOrNull { it.exists() } ?: return false
            return existing.parentFile == null || !existing.list().isNullOrEmpty()
        }

        fun discover(processes: List<RunningProcess>, saved: List<App>, own: OwnApp, programs: DesktopPrograms): List<InstalledApp> {
            val savedByPath = saved.associateBy { (it.path ?: it.packageName).lowercase() }
            val savedById = saved.associateBy { it.packageName.lowercase() }
            return processes
                .filter { it.executable.name.isNotBlank() && !own.isOwn(it.flatpak ?: it.executable.path) }
                .groupBy { it.flatpak ?: it.executable.path.lowercase() }
                .values
                .map { copies ->
                    copies.first().flatpak?.let { app ->
                        return@map InstalledApp(app, app, isSystemApp = false, isLaunchable = true, path = null)
                    }
                    val file = copies.first().executable
                    val isProcess = copies.none { it.isProgram }
                    val owner = copies.map { it.owner }.distinct().singleOrNull()
                    InstalledApp(
                        packageName = savedByPath[file.path.lowercase()]?.packageName
                            ?: savedById[programs.stableId(file.path).lowercase()]?.packageName
                            ?: programs.stableId(file.path),
                        name = file.nameWithoutExtension,
                        isSystemApp = isProcess,
                        isLaunchable = !isProcess,
                        path = file.path,
                        owner = owner
                    )
                }
        }
    }
}
