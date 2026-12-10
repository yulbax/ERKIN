package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.util.absoluteUrl
import io.github.yulbax.erkin.util.scheme
import io.github.yulbax.erkin.data.byedpi.SiteHosts
import io.github.yulbax.erkin.data.byedpi.SiteListBackup
import io.github.yulbax.erkin.data.byedpi.SiteListDraft
import io.github.yulbax.erkin.data.profile.ChainEntry
import io.github.yulbax.erkin.data.profile.DeviceIdentity
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProxyChain
import io.github.yulbax.erkin.data.profile.ServerKind
import io.github.yulbax.erkin.data.profile.ServerSort
import io.github.yulbax.erkin.data.profile.isLink
import io.github.yulbax.erkin.data.profile.kind
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.util.readBounded
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.DnsList
import io.github.yulbax.erkin.vpn.core.DnsTransport
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import kotlinx.io.Source
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import io.github.yulbax.erkin.vpn.core.BalancerMode

object BackupCodec {
    private const val MAX_PACKAGE_NAME_LENGTH = 255
    private const val MAX_PROFILE_NAME_LENGTH = 512
    private const val MAX_LINK_LENGTH = 16 * 1024
    private const val MAX_OUTBOUND_LENGTH = 256 * 1024
    private const val MAX_BYEDPI_ARGS_LENGTH = 16 * 1024
    private const val MAX_DNS_LENGTH = 255
    private const val MAX_DNS_LIST_LENGTH = (MAX_DNS_LENGTH + 1) * (DnsList.MAX_SERVERS + 1)
    private const val MAX_SITE_LISTS = 200

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun encode(backup: AppConfigBackup): String =
        json.encodeToString(AppConfigBackup.serializer(), backup)

    fun decode(text: String): AppConfigBackup? =
        runCatching { json.decodeFromString(AppConfigBackup.serializer(), text) }
            .getOrNull()
            ?.let { backup ->
                val legacy = legacySettings(text)
                backup.copy(
                    rules = backup.rules?.map(RoutingRuleEntity::upgraded),
                    directAppsTunneled = legacy?.tunnelDirectApps == true,
                    settings = backup.settings?.withLegacySort(legacy)
                )
            }
            ?.takeIf(::isValid)

    private fun legacySettings(text: String): LegacySettings? =
        runCatching { json.decodeFromString(LegacyBackup.serializer(), text).settings }.getOrNull()

    @Serializable
    private class LegacyBackup(val settings: LegacySettings? = null)

    private fun SettingsEntity.withLegacySort(legacy: LegacySettings?): SettingsEntity =
        if (legacy?.serverSort == null && legacy?.sortServersByPing == false) copy(serverSort = ServerSort.MANUAL.wire) else this

    @Serializable
    private class LegacySettings(
        val tunnelDirectApps: Boolean = false,
        val sortServersByPing: Boolean? = null,
        val serverSort: String? = null
    )

    fun read(input: Source): AppConfigBackup? =
        runCatching { input.readBounded(AppConfigBackup.MAX_IMPORT_BYTES).decodeToString() }
            .getOrNull()
            ?.let(::decode)

    fun isValid(backup: AppConfigBackup): Boolean {
        if (backup.version !in AppConfigBackup.MIN_SUPPORTED_VERSION..AppConfigBackup.CURRENT_VERSION) {
            return false
        }
        if (backup.apps == null && backup.settings == null && backup.profiles == null && backup.rules == null && backup.hwid == null) return false
        if (backup.hwid?.let(DeviceIdentity::isValidHwid) == false) return false
        if ((backup.apps?.size ?: 0) > AppConfigBackup.MAX_ENTRIES_PER_SECTION) return false
        if ((backup.profiles?.size ?: 0) > AppConfigBackup.MAX_ENTRIES_PER_SECTION) return false
        if ((backup.rules?.size ?: 0) > AppConfigBackup.MAX_ENTRIES_PER_SECTION) return false
        if ((backup.appServers?.size ?: 0) > AppConfigBackup.MAX_ENTRIES_PER_SECTION) return false
        if ((backup.profiles?.count { it.selected } ?: 0) > 1) return false
        if (backup.apps?.any(::isInvalidAppBackup) == true) return false
        if (backup.settings?.let(::isValidSettingsBackup) == false) return false
        if (backup.profiles?.let(::isValidProfilesBackup) == false) return false
        if (backup.rules?.any { !isValidRuleBackup(it) } == true) return false
        if ((backup.siteLists?.size ?: 0) > MAX_SITE_LISTS) return false
        if (backup.siteLists?.any { !isValidSiteListBackup(it) } == true) return false
        return true
    }

    private fun isValidSiteListBackup(list: SiteListBackup): Boolean =
        (list.name?.length ?: 0) <= SiteListDraft.MAX_NAME_LENGTH && (list.sites?.size ?: 0) <= SiteHosts.MAX_SITES

    private fun isInvalidAppBackup(entry: Map.Entry<String, String>): Boolean {
        val packageName = entry.key
        return packageName.isBlank() ||
            packageName.length > MAX_PACKAGE_NAME_LENGTH ||
            packageName.any(Char::isWhitespace) ||
            ConnectionType.fromWire(entry.value) == null
    }

    private fun isValidSettingsBackup(settings: SettingsEntity): Boolean =
        settings.mtu in NetworkOptions.MTU_RANGE &&
            settings.byeDpiArgs.length <= MAX_BYEDPI_ARGS_LENGTH &&
            Ipv6Mode.isKnownWire(settings.ipv6Mode) &&
            settings.dnsRemote.length <= MAX_DNS_LIST_LENGTH && DnsList.isNormalized(settings.dnsRemote, RemoteDns::normalize) &&
            settings.dnsDirect.length <= MAX_DNS_LIST_LENGTH && ServiceDns.isValidStored(settings.dnsDirect) &&
            DnsList.isNormalized(settings.byeDpiDnsAddress, ByeDpiDns::normalizeAddress) &&
            DnsTransport.isKnownWire(settings.byeDpiDnsTransport) &&
            (settings.newAppsConnectionType.isBlank() || ConnectionType.fromWire(settings.newAppsConnectionType) != null) &&
            ServerSort.fromWire(settings.serverSort) != null &&
            HomeCardPosition.fromWire(settings.homeCardPosition) != null &&
            ThemeMode.fromWire(settings.themeMode) != null &&
            Palette.fromWire(settings.palette) != null &&
            BalancerMode.fromWire(settings.balancerMode) != null &&
            settings.byeDpiSearchSni.length <= MAX_DNS_LENGTH &&
            (settings.preferredFingerprint.isBlank() ||
                TlsFingerprint.fromWire(settings.preferredFingerprint) != null)

    private fun isValidRuleBackup(rule: RoutingRuleEntity): Boolean {
        val match = RuleMatch.fromWire(rule.type) ?: return false
        if (RuleTarget.fromWire(rule.target) == null) return false
        return match.normalize(rule.value) == rule.value
    }

    private fun isValidProfilesBackup(backups: List<ProfileBackup>): Boolean {
        val linkIds = backups.map { it.toEntity() }.filter { it.isLink && it.id != 0L }.map { it.id }
        if (linkIds.size != linkIds.toSet().size) return false
        return backups.all { backup ->
            val profile = backup.toEntity()
            when (val kind = profile.kind) {
                is ServerKind.Link -> isValidSubscriptionUrl(backup.subscriptionUrl) && isValidProfileBackup(profile)
                is ServerKind.Chain -> isValidChainBackup(profile, kind.chain, linkIds.toSet())
            }
        }
    }

    private fun isValidChainBackup(profile: ProfileEntity, chain: ProxyChain?, linkIds: Set<Long>): Boolean {
        if (chain == null || profile.name.isBlank() || profile.name.length > MAX_PROFILE_NAME_LENGTH) return false
        return chain.isValid && chain.serverIds.all { it in linkIds }
    }

    private fun isValidProfileBackup(profile: ProfileEntity): Boolean {
        if (profile.name.isBlank() || profile.name.length > MAX_PROFILE_NAME_LENGTH) return false
        if (profile.link.isBlank() || profile.link.length > MAX_LINK_LENGTH) return false
        if (profile.outboundJson.isBlank() || profile.outboundJson.length > MAX_OUTBOUND_LENGTH) return false

        val parsed = LinkParser.parse(profile.link) ?: return false
        if (parsed.protocol.wire != profile.type) return false
        val server = parsed.protocol.handler.server(parsed.proxy) ?: return false
        return server.host.isNotBlank() && server.port in 1..65535
    }

    private fun isValidSubscriptionUrl(value: String): Boolean {
        if (value.isBlank()) return true
        if (value.length > MAX_LINK_LENGTH) return false
        val url = absoluteUrl(value) ?: return false
        return url.scheme in setOf("http", "https") && url.host.isNotBlank()
    }
}
