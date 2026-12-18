package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.profile.Channel
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.service.HostProcess
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

data class AppMerge(val keep: String, val drop: List<String>, val channels: Map<ProfileId, Channel>)

data class RunningProcess(
    val executable: String,
    val isProgram: Boolean,
    val owner: String? = null,
    val packaged: String? = null
)

class OwnApp(private val executable: String?, private val packaged: String?) {
    fun isOwn(id: String): Boolean = id == packaged || executableName(id) == executable
}

interface HostPrograms : ProgramIds {
    fun catalog(): List<InstalledApp>

    fun running(hostProcesses: () -> List<HostProcess>): List<RunningProcess>

    fun matching(query: String): List<String>

    val listsEveryProgram: Boolean get() = false

    fun everything(): List<String> = emptyList()
}

object DesktopLaunchers {
    private const val SYSTEMD = "systemd"
    private const val APP_UNIT_PREFIX = "app-"
    private const val SERVICE_SUFFIX = ".service"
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
                isProgram = isPackagedProgram(process) || startedByDesktop(byPid[process.parent]?.name, process.unit),
                owner = process.owner?.removeSuffix(ListedApps.DELETED_SUFFIX),
                packaged = process.packaged
            )
        }
    }

    private fun isPackagedProgram(process: HostProcess): Boolean = process.packaged != null && process.unit?.endsWith(SERVICE_SUFFIX) != true
}

class ProcessInstalledApps(
    private val profiles: ProfileRepository,
    private val own: OwnApp,
    private val scope: CoroutineScope,
    private val hostProcesses: (ruled: List<String>) -> List<HostProcess>,
    private val programs: HostPrograms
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
    @Volatile private var running: List<InstalledApp> = emptyList()

    init {
        scope.launch {
            while (true) {
                discoverApps()
                delay(REFRESH_INTERVAL)
            }
        }
        scope.launch {
            profiles.active.map { it.id }.distinctUntilChanged().drop(1).collect { discoverApps() }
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
            mergeDuplicates()
            val profile = profiles.active()
            val known = profiles.knownApps.first()
            val saved = known.withChannels(profile.channels)
            val catalog = currentCatalog()
            val running = discover(programs.running { hostProcesses(profile.ownChannels.keys.toList()) }, known, own, programs)
            this.running = running
            profiles.learn(running.filterNot { it.isSystemApp })
            _installedApps.value = ListedApps.of(running, saved, catalog, profile.newApps, programs, own::isOwn, profile.inherits)
            _error.value = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _error.value = error.message ?: "Failed to list running programs"
        } finally {
            _isLoading.value = false
        }
    }

    private suspend fun mergeDuplicates() {
        val duplicates = duplicates(profiles.knownApps.first(), programs)
        if (duplicates.isNotEmpty()) profiles.merge(merges(duplicates, profiles.all(), programs))
    }

    override suspend fun programsMatching(query: String): List<InstalledApp> = withContext(Dispatchers.IO) { foundAt(programs.matching(query)) }

    override val listsEveryProgram: Boolean get() = programs.listsEveryProgram

    override suspend fun everyProgram(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val owners = running.mapNotNull { app -> app.owner?.let { (app.path ?: app.packageName) to it } }.toMap()
        foundAt(programs.everything()).map { app -> app.copy(owner = owners[app.path ?: app.packageName]) }
    }

    private fun foundAt(paths: List<String>): List<InstalledApp> = paths
        .map { path -> programs.stableId(path) to path }
        .filterNot { (id, path) -> own.isOwn(id) || own.isOwn(path) }
        .distinctBy { (id, _) -> id }
        .map { (id, path) -> found(id, path.takeIf { isExecutablePath(id) }) }

    private fun found(id: String, path: String?): InstalledApp {
        val name = catalog.firstOrNull { it.packageName == id }?.name ?: SnapApps.nameOf(executableName(id))
        return InstalledApp(id, name, isSystemApp = false, isLaunchable = true, path = path)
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

        fun duplicates(known: List<AppEntity>, ids: ProgramIds): List<List<AppEntity>> =
            known.groupBy { ListedApps.keyOf(it.packageName, it.path, ids) }
                .values
                .filter { same -> same.size > 1 && same.any { it.path != null || isExecutablePath(it.packageName) } }

        fun merges(duplicates: List<List<AppEntity>>, profiles: List<Profile>, ids: ProgramIds): List<AppMerge> = duplicates.map { same ->
            val keep = same.minWith(compareBy({ ids.stableId(it.path ?: it.packageName) != it.packageName }, { it.packageName })).packageName
            val names = same.map { it.packageName }
            AppMerge(
                keep = keep,
                drop = names - keep,
                channels = profiles.mapNotNull { profile ->
                    names.filter { it in profile.channels }
                        .minWithOrNull(compareBy({ !profile.isOwn(profile.channels.getValue(it)) }, { it != keep }, { it }))
                        ?.let { profile.id to profile.channels.getValue(it) }
                }.toMap()
            )
        }

        fun discover(processes: List<RunningProcess>, known: List<AppEntity>, own: OwnApp, ids: ProgramIds): List<InstalledApp> {
            val knownByPath = known.associateBy { (it.path ?: it.packageName).lowercase() }
            val knownById = known.associateBy { it.packageName.lowercase() }
            return processes
                .filter { executableName(it.executable).isNotBlank() && !own.isOwn(it.packaged ?: it.executable) }
                .groupBy { it.packaged ?: it.executable.lowercase() }
                .values
                .map { copies ->
                    val isProcess = copies.none { it.isProgram }
                    copies.first().packaged?.let { app ->
                        return@map InstalledApp(app, SnapApps.nameOf(app), isSystemApp = isProcess, isLaunchable = !isProcess, path = null)
                    }
                    val path = copies.first().executable
                    val owner = copies.map { it.owner }.distinct().singleOrNull()
                    InstalledApp(
                        packageName = knownByPath[path.lowercase()]?.packageName
                            ?: knownById[ids.stableId(path).lowercase()]?.packageName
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
