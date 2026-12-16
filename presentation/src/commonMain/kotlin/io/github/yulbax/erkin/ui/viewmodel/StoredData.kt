package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerTree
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
    val profile: Profile,
    val servers: List<ServerEntity>,
    val groups: List<ServerGroupEntity>
) {
    val tree: ServerTree by lazy { ServerTree(servers, groups.associateBy { it.id }, profile.main, settings.subscriptionUpdateHours) }
}

class StoredDataCache(
    settingsRepository: SettingsRepository,
    profileRepository: ProfileRepository,
    serverRepository: ServerRepository,
    log: AppLog
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val created = TimeSource.Monotonic.markNow()

    val current: StateFlow<StoredData?> = combine(
        settingsRepository.settings,
        profileRepository.active,
        serverRepository.servers,
        serverRepository.groups,
        ::StoredData
    ).stateIn(scope, SharingStarted.Eagerly, null)

    private val loaded: Flow<StoredData> = current.filterNotNull()

    val settings: Flow<SettingsEntity> = loaded.map { it.settings }.distinctUntilChanged()
    val profile: Flow<Profile> = loaded.map { it.profile }.distinctUntilChanged()
    val servers: Flow<List<ServerEntity>> = loaded.map { it.servers }.distinctUntilChanged()
    val tree: Flow<ServerTree> = loaded
        .distinctUntilChanged { old, new -> old.servers == new.servers && old.groups == new.groups && old.profile.main == new.profile.main }
        .map { it.tree }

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
