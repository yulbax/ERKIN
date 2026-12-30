package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.byedpi.SiteListBackup
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.vpn.core.ServiceDns
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Serializable
internal class LegacyBackup(
    private val version: Int = OLDEST_VERSION,
    private val apps: Map<String, String>? = null,
    private val appServers: Map<String, Long>? = null,
    private val rules: List<LegacyRule>? = null,
    private val settings: JsonObject? = null,
    @SerialName("profiles") private val servers: List<JsonObject>? = null,
    private val siteLists: List<SiteListBackup>? = null,
    private val hwid: String? = null,
    @SerialName("presets") private val otherProfiles: List<OtherProfile>? = null
) {
    @Serializable
    internal class OtherProfile(
        val name: String,
        val settings: ProfileSettings = ProfileSettings(),
        val apps: Map<String, String> = emptyMap(),
        val appServers: Map<String, Long>? = null,
        val rules: List<LegacyRule> = emptyList(),
        val serverId: Long? = null
    )

    @Serializable
    private class SelectedMark(val selected: Boolean = false)

    @Serializable
    private class OldSettings(
        val tunnelDirectApps: Boolean = false,
        val sortServersByPing: Boolean? = null,
        val serverSort: String? = null
    )

    fun upgraded(json: Json, appsCanBypass: Boolean): AppConfigBackup? {
        val old = settings?.let { json.decodeFromJsonElement(OldSettings.serializer(), it) }
        val selected = servers.orEmpty().map { json.decodeFromJsonElement(SelectedMark.serializer(), it).selected }
        if (selected.count { it } > 1) return null
        val stored = servers?.mapIndexed { index, element ->
            val server = json.decodeFromJsonElement(ServerBackup.serializer(), element)
            if (server.id == 0L) server.copy(id = -1L - index) else server
        }
        val main = stored?.getOrNull(selected.indexOf(true))
        val wholeGroup = main?.groupId?.takeIf { main.wholeGroup }
        val bypassed = appsCanBypass && version < BYPASS_VERSION && old?.tunnelDirectApps != true
        val current = ProfileBackup(
            uid = ProfileEntity.newUid(),
            active = true,
            mainServer = main?.id?.takeIf { wholeGroup == null },
            mainGroup = wholeGroup,
            settings = settings?.let { json.decodeFromJsonElement(ProfileSettings.serializer(), it) } ?: ProfileSettings(),
            apps = apps.orEmpty(),
            appServers = appServers.orEmpty(),
            rules = upgraded(rules.orEmpty())
        )
        val others = otherProfiles.orEmpty().map { other ->
            ProfileBackup(
                uid = ProfileEntity.newUid(),
                name = other.name,
                mainServer = other.serverId,
                settings = other.settings,
                apps = other.apps,
                appServers = other.appServers.orEmpty(),
                rules = upgraded(other.rules)
            )
        }
        val holdsCurrent = apps != null || rules != null || settings != null
        return AppConfigBackup(
            version = AppConfigBackup.CURRENT_VERSION,
            profiles = (listOfNotNull(current.takeIf { holdsCurrent }) + others).map { it.upgraded(bypassed) }.ifEmpty { null },
            servers = stored,
            settings = settings?.let { json.decodeFromJsonElement(SettingsEntity.serializer(), it).withOldSort(old) },
            siteLists = siteLists,
            hwid = hwid
        )
    }

    private fun upgraded(rules: List<LegacyRule>): List<RuleBackup> = LegacyRule.toBackup(rules.map(LegacyRule::upgraded))

    private fun ProfileBackup.upgraded(bypassed: Boolean): ProfileBackup {
        val ruledApps = rules.mapNotNullTo(HashSet()) { it.app }
        fun channel(app: String?, wire: String): String =
            if (bypassed && wire == ConnectionType.DIRECT.wire && app !in ruledApps) ConnectionType.BYPASS.wire else wire
        return copy(
            settings = settings.copy(
                newAppsConnectionType = channel(null, settings.newAppsConnectionType),
                dnsDirect = if (version < SYSTEM_RESOLVER_VERSION) ServiceDns.withSystem(settings.dnsDirect) else settings.dnsDirect
            ),
            apps = apps.mapValues { (app, wire) -> channel(app, wire) }
        )
    }

    private fun SettingsEntity.withOldSort(old: OldSettings?): SettingsEntity =
        if (old?.serverSort == null && old?.sortServersByPing == false) copy(serverSort = ServerSort.MANUAL.wire) else this

    companion object {
        const val OLDEST_VERSION = 1
        const val LAST_VERSION = 10
        private const val BYPASS_VERSION = 9
        private const val SYSTEM_RESOLVER_VERSION = 10
    }
}
