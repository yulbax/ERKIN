package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.service.HostProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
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

data class RunningProcess(
    val executable: String,
    val isProgram: Boolean,
    val owner: String? = null,
    val flatpak: String? = null
)

class OwnApp(private val executable: String?, private val flatpak: String?) {
    fun isOwn(id: String): Boolean = id == flatpak || executableName(id) == executable
}

interface HostPrograms : ProgramIds {
    fun catalog(): List<InstalledApp>

    fun running(hostProcesses: () -> List<HostProcess>): List<RunningProcess>

    fun matching(query: String): List<String>
}

object DesktopLaunchers {
    private const val SYSTEMD = "systemd"
    private const val APP_UNIT_PREFIX = "app-"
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
                owner = process.owner?.removeSuffix(ListedApps.DELETED_SUFFIX),
                flatpak = process.flatpak
            )
        }
    }
}

class ProcessInstalledApps(
    private val database: AppDatabase,
    private val own: OwnApp,
    private val scope: CoroutineScope,
    private val hostProcesses: (ruled: List<String>) -> List<HostProcess>,
    private val programs: HostPrograms,
    private val newAppsType: suspend () -> ConnectionType
) : InstalledAppsSource {

    private val _installedApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    override val installedApps: StateFlow<List<InstalledApp>> = _installedApps.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    private val refreshMutex = Mutex()
    private var catalog: List<InstalledApp> = emptyList()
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
            _installedApps.value = ListedApps.of(running, saved, catalog, newApps, programs, own::isOwn)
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

    private fun currentCatalog(): List<InstalledApp> {
        if (catalogReadAt?.let { it.elapsedNow() < CATALOG_INTERVAL } == true) return catalog
        catalog = runCatching { programs.catalog() }.getOrDefault(catalog)
        catalogReadAt = TimeSource.Monotonic.markNow()
        return catalog
    }

    companion object {
        private val REFRESH_INTERVAL = 15_000.milliseconds
        private val CATALOG_INTERVAL = 5.minutes

        fun executableOf(command: String): String = command.removeSuffix(ListedApps.DELETED_SUFFIX)

        fun duplicates(saved: List<App>, newApps: ConnectionType, ids: ProgramIds): List<AppMerge> {
            val keepFirst = compareBy<App>({ !it.hasOwnChannel(newApps) }, { !isExecutablePath(it.packageName) }, { it.packageName })
            return saved.filter { it.path != null || isExecutablePath(it.packageName) }
                .groupBy { ListedApps.keyOf(it.packageName, it.path, ids) }
                .values
                .filter { it.size > 1 }
                .map { same ->
                    val keep = same.minWith(keepFirst)
                    AppMerge(keep.packageName, same.map { it.packageName } - keep.packageName)
                }
        }

        fun discover(processes: List<RunningProcess>, saved: List<App>, own: OwnApp, ids: ProgramIds): List<InstalledApp> {
            val savedByPath = saved.associateBy { (it.path ?: it.packageName).lowercase() }
            val savedById = saved.associateBy { it.packageName.lowercase() }
            return processes
                .filter { executableName(it.executable).isNotBlank() && !own.isOwn(it.flatpak ?: it.executable) }
                .groupBy { it.flatpak ?: it.executable.lowercase() }
                .values
                .map { copies ->
                    copies.first().flatpak?.let { app ->
                        return@map InstalledApp(app, app, isSystemApp = false, isLaunchable = true, path = null)
                    }
                    val path = copies.first().executable
                    val isProcess = copies.none { it.isProgram }
                    val owner = copies.map { it.owner }.distinct().singleOrNull()
                    InstalledApp(
                        packageName = savedByPath[path.lowercase()]?.packageName
                            ?: savedById[ids.stableId(path).lowercase()]?.packageName
                            ?: ids.stableId(path),
                        name = executableName(path).substringBeforeLast('.'),
                        isSystemApp = isProcess,
                        isLaunchable = !isProcess,
                        path = path,
                        owner = owner
                    )
                }
        }
    }
}
