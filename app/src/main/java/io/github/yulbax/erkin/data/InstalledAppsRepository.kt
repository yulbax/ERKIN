package io.github.yulbax.erkin.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.vpn.VpnCommandBus
import org.koin.core.annotation.Single

@Single(createdAtStart = true, binds = [InstalledAppsSource::class])
class InstalledAppsRepository(
    context: Context,
    private val appDao: AppDao,
    private val profiles: ProfileRepository,
    private val log: AppLog,
    private val commandBus: VpnCommandBus
) : InstalledAppsSource {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _installedApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    override val installedApps: StateFlow<List<InstalledApp>> = _installedApps.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val packageName = intent.data?.schemeSpecificPart ?: return
            if (packageName == appContext.packageName) return
            val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)

            scope.launch {
                try {
                    when (intent.action) {
                        Intent.ACTION_PACKAGE_ADDED -> addOrUpdatePackage(packageName, replacing)
                        Intent.ACTION_PACKAGE_FULLY_REMOVED -> if (!replacing) removePackage(packageName)
                    }
                    _error.value = null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    _error.value = error.message ?: "Failed to update apps"
                }
            }
        }
    }

    init {
        registerReceiver()
        sync()
    }

    override fun retry() {
        _isLoading.value = true
        _error.value = null
        sync()
    }

    override fun refresh() {
        scope.launch { syncCatching() }
    }

    private fun sync() {
        scope.launch { syncCatching() }
    }

    private suspend fun syncCatching() {
        try {
            if (fullSync()) _isLoading.value = false
            _error.value = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log.w(TAG, "listing apps failed", error)
            _error.value = error.message ?: "Failed to load apps"
            _isLoading.value = false
        }
    }

    private fun registerReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            appContext.registerReceiver(packageReceiver, filter)
        }
    }

    private suspend fun fullSync(): Boolean {
        val packageManager = appContext.packageManager
        val launchablePackages = packageManager.launchablePackages()
        val systemList = packageManager.getInstalledApplications(0)
        if (systemList.none { it.packageName == appContext.packageName }) {
            log.w(TAG, "the system hid the app list (${systemList.size} apps returned)")
            return false
        }
        val installed = systemList
            .asSequence()
            .filter { it.packageName != appContext.packageName }
            .map { it.toInstalledApp(packageManager, it.packageName in launchablePackages) }
            .sortedBy { it.name.lowercase() }
            .toList()
        log.i(TAG, "listed ${installed.size} apps: ${installed.count { !it.isSystemApp }} user, ${installed.count { it.isLaunchable }} launchable")

        record(installed)
        _installedApps.value = installed
        return true
    }

    private suspend fun addOrUpdatePackage(packageName: String, replacing: Boolean) {
        val packageManager = appContext.packageManager
        val installed = runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            info.toInstalledApp(packageManager, packageName in packageManager.launchablePackages(packageName))
        }.getOrNull() ?: return

        val channel = profiles.active().channels[packageName]
        record(listOf(installed))
        if (channel != null && !replacing && RoutedApps.from(mapOf(packageName to channel)).tunneledPackages.isNotEmpty()) commandBus.reapplyApps()
        _installedApps.value = (_installedApps.value.filterNot { it.packageName == packageName } + installed)
            .sortedBy { it.name.lowercase() }
    }

    private suspend fun removePackage(packageName: String) {
        _installedApps.value = _installedApps.value.filterNot { it.packageName == packageName }
    }

    private suspend fun record(installed: List<InstalledApp>) {
        val known = appDao.getAll().associateBy { it.packageName }
        val renamed = installed.map { it.entry() }.filter { entry -> known[entry.packageName]?.let { it != entry } == true }
        if (renamed.isNotEmpty()) appDao.upsert(renamed)
        profiles.learn(installed)
    }

    private fun PackageManager.launchablePackages(packageName: String? = null): Set<String> =
        LAUNCHER_CATEGORIES
            .flatMap { queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it).setPackage(packageName), 0) }
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()

    private fun ApplicationInfo.toInstalledApp(
        packageManager: PackageManager,
        isLaunchable: Boolean
    ) = InstalledApp(
        packageName = packageName,
        name = runCatching { packageManager.getApplicationLabel(this).toString() }
            .getOrDefault(packageName),
        isSystemApp = flags and ApplicationInfo.FLAG_SYSTEM != 0,
        isLaunchable = isLaunchable
    )

    private companion object {
        const val TAG = "Apps"
        val LAUNCHER_CATEGORIES = listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)
    }
}
