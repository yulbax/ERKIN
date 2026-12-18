package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.byedpi.SiteListBackup
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import kotlinx.serialization.Serializable

@Serializable
data class AppConfigBackup(
    val version: Int,
    val profiles: List<ProfileBackup>? = null,
    val servers: List<ServerBackup>? = null,
    val settings: SettingsEntity? = null,
    val siteLists: List<SiteListBackup>? = null,
    val hwid: String? = null
) {
    companion object {
        const val CURRENT_VERSION = 11
        const val MAX_IMPORT_BYTES = 5L * 1024 * 1024
        const val MAX_ENTRIES_PER_SECTION = 10_000
        const val MAX_PROFILES = 100
    }
}

@Serializable
data class ProfileBackup(
    val uid: String,
    val name: String = "",
    val active: Boolean = false,
    val mainServer: Long? = null,
    val mainGroup: Long? = null,
    val settings: ProfileSettings = ProfileSettings(),
    val apps: Map<String, String> = emptyMap(),
    val appServers: Map<String, Long> = emptyMap(),
    val explicitApps: Boolean = false,
    val rules: List<RoutingRuleEntity> = emptyList()
)
