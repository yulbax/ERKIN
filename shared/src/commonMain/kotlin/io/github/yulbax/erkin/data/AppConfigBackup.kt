package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.byedpi.SiteListBackup
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.vpn.core.ServiceDns
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class AppConfigBackup(
    val version: Int = MIN_SUPPORTED_VERSION,
    val apps: Map<String, String>? = null,
    val settings: SettingsEntity? = null,
    @SerialName("profiles") val servers: List<ServerBackup>? = null,
    val rules: List<RoutingRuleEntity>? = null,
    val appServers: Map<String, Long>? = null,
    val siteLists: List<SiteListBackup>? = null,
    val hwid: String? = null,
    @Transient val directAppsTunneled: Boolean = false
) {
    fun adaptedTo(appsCanBypass: Boolean): AppConfigBackup {
        val ruleApps = rules.orEmpty().mapNotNullTo(HashSet()) { it.app }
        val bypass = ConnectionType.BYPASS.wire
        val direct = ConnectionType.DIRECT.wire
        fun channel(app: String?, wire: String): String = when {
            !appsCanBypass && app == null && wire == bypass -> direct
            appsCanBypass && version < BYPASS_VERSION && !directAppsTunneled && wire == direct && app !in ruleApps -> bypass
            else -> wire
        }
        return copy(
            apps = apps?.mapValues { (app, wire) -> channel(app, wire) },
            settings = settings?.let {
                it.copy(
                    newAppsConnectionType = channel(null, it.newAppsConnectionType),
                    dnsDirect = if (version < SYSTEM_RESOLVER_VERSION) ServiceDns.withSystem(it.dnsDirect) else it.dnsDirect
                )
            }
        )
    }

    companion object {
        const val MIN_SUPPORTED_VERSION = 1
        const val CURRENT_VERSION = 10
        private const val BYPASS_VERSION = 9
        private const val SYSTEM_RESOLVER_VERSION = 10
        const val MAX_IMPORT_BYTES = 5L * 1024 * 1024
        const val MAX_ENTRIES_PER_SECTION = 10_000
    }
}
