package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.AppDao
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import io.github.yulbax.erkin.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

data class StoredData(
    val settings: SettingsEntity,
    val apps: List<App>,
    val profiles: List<ProfileEntity>,
    val selected: ProfileEntity?,
    val groups: List<ServerGroupEntity>
)

class StoredDataCache(
    settingsRepository: SettingsRepository,
    appDao: AppDao,
    profileRepository: ProfileRepository,
    log: AppLog
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val created = TimeSource.Monotonic.markNow()

    val current: StateFlow<StoredData?> = combine(
        settingsRepository.settings,
        appDao.getAllApps(),
        profileRepository.profiles,
        profileRepository.selected,
        profileRepository.groups,
        ::StoredData
    ).stateIn(scope, SharingStarted.Eagerly, null)

    private val loaded: Flow<StoredData> = current.filterNotNull()

    val settings: Flow<SettingsEntity> = loaded.map { it.settings }.distinctUntilChanged()
    val apps: Flow<List<App>> = loaded.map { it.apps }.distinctUntilChanged()
    val profiles: Flow<List<ProfileEntity>> = loaded.map { it.profiles }.distinctUntilChanged()
    val selected: Flow<ProfileEntity?> = loaded.map { it.selected }.distinctUntilChanged()
    val groups: Flow<List<ServerGroupEntity>> = loaded.map { it.groups }.distinctUntilChanged()

    val isLoaded: Boolean get() = current.value != null

    init {
        scope.launch {
            loaded.first()
            log.i(TAG, "stored data loaded in ${created.elapsedNow().inWholeMilliseconds} ms")
        }
    }

    suspend fun awaitLoaded(): Boolean = withTimeoutOrNull(WAIT) { loaded.first() } != null

    fun waitedEnough(since: TimeSource.Monotonic.ValueTimeMark): Boolean = isLoaded || since.elapsedNow() >= WAIT

    private companion object {
        const val TAG = "StoredData"
        val WAIT: Duration = 500.milliseconds
    }
}
