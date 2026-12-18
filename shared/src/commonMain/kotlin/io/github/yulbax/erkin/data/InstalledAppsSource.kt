package io.github.yulbax.erkin.data

import kotlinx.coroutines.flow.StateFlow

data class InstalledApp(
    val packageName: String,
    val name: String,
    val isSystemApp: Boolean,
    val isLaunchable: Boolean,
    val path: String? = null,
    val owner: String? = null
) {
    val isRegular: Boolean get() = !isSystemApp || isLaunchable

    fun entry(): AppEntity = AppEntity(packageName, name, isSystemApp, path)
}

interface InstalledAppsSource {
    val installedApps: StateFlow<List<InstalledApp>>
    val isLoading: StateFlow<Boolean>
    val error: StateFlow<String?>

    fun retry()
    fun refresh()

    suspend fun programsMatching(query: String): List<InstalledApp> = emptyList()

    val listsEveryProgram: Boolean get() = false

    suspend fun everyProgram(): List<InstalledApp> = emptyList()
}
