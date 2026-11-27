package io.github.yulbax.erkin.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SettingsRepository(
    private val database: AppDatabase,
    private val settingsDao: SettingsDao
) {
    val settings: Flow<SettingsEntity> = settingsDao.observeSettings()
        .map { it ?: SettingsEntity() }

    suspend fun update(transform: (SettingsEntity) -> SettingsEntity) {
        database.transaction {
            val current = settingsDao.getSettings() ?: SettingsEntity()
            settingsDao.upsertSettings(transform(current).copy(id = SETTINGS_ID))
        }
    }

    suspend fun changeNewAppsChannel(to: ConnectionType, known: List<InstalledApp>, platformDefault: ConnectionType) {
        database.transaction {
            val current = settingsDao.getSettings() ?: SettingsEntity()
            val before = current.newAppsConnectionType(platformDefault)
            if (before != to) {
                database.appDao().addApps(known.map { App(it.packageName, it.name, it.isSystemApp, before, path = it.path) })
            }
            settingsDao.upsertSettings(current.copy(id = SETTINGS_ID, newAppsConnectionType = to.wire))
        }
    }

    private companion object {
        const val SETTINGS_ID = 1
    }
}
