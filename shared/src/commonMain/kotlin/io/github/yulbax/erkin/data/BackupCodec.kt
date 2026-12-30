package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.util.absoluteUrl
import io.github.yulbax.erkin.util.scheme
import io.github.yulbax.erkin.data.byedpi.SiteHosts
import io.github.yulbax.erkin.data.byedpi.SiteListBackup
import io.github.yulbax.erkin.data.byedpi.SiteListDraft
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.DeviceIdentity
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.data.server.isLink
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.proxy.LinkParser
import io.github.yulbax.erkin.util.readBounded
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.DnsList
import io.github.yulbax.erkin.vpn.core.DnsTransport
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.ServiceDns
import io.github.yulbax.erkin.vpn.core.TlsFingerprint
import kotlinx.io.Source
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import io.github.yulbax.erkin.vpn.core.BalancerMode

object BackupCodec {
    private const val MAX_PACKAGE_NAME_LENGTH = 255
    private const val MAX_SERVER_NAME_LENGTH = 512
    private const val MAX_LINK_LENGTH = 16 * 1024
    private const val MAX_OUTBOUND_LENGTH = 256 * 1024
    private const val MAX_BYEDPI_ARGS_LENGTH = 16 * 1024
    private const val MAX_DNS_LENGTH = 255
    private const val MAX_DNS_LIST_LENGTH = (MAX_DNS_LENGTH + 1) * (DnsList.MAX_SERVERS + 1)
    private const val MAX_SITE_LISTS = 200
    private const val MAX_UID_LENGTH = 64

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun encode(backup: AppConfigBackup): String =
        json.encodeToString(AppConfigBackup.serializer(), backup)

    fun decode(text: String, appsCanBypass: Boolean): AppConfigBackup? = runCatching {
        val version = json.decodeFromString(FormatVersion.serializer(), text).version
        when (version) {
            in LegacyBackup.OLDEST_VERSION..LegacyBackup.LAST_VERSION -> json.decodeFromString(LegacyBackup.serializer(), text).upgraded(json, appsCanBypass)
            LegacyRule.LAST_BACKUP_VERSION -> {
                val upgraded = LegacyRule.upgradedBackup(json, json.parseToJsonElement(text).jsonObject)
                json.decodeFromJsonElement(AppConfigBackup.serializer(), upgraded)
            }
            else -> json.decodeFromString(AppConfigBackup.serializer(), text)
        }
    }.getOrNull()?.takeIf(::isValid)?.let { if (appsCanBypass) it else it.copy(profiles = it.profiles?.map(::withoutBypassForNewApps)) }

    private fun withoutBypassForNewApps(profile: ProfileBackup): ProfileBackup =
        if (profile.settings.newAppsConnectionType != ConnectionType.BYPASS.wire) profile
        else profile.copy(settings = profile.settings.copy(newAppsConnectionType = ConnectionType.DIRECT.wire))

    @Serializable
    private class FormatVersion(val version: Int = LegacyBackup.OLDEST_VERSION)

    fun read(input: Source, appsCanBypass: Boolean): AppConfigBackup? =
        runCatching { input.readBounded(AppConfigBackup.MAX_IMPORT_BYTES).decodeToString() }
            .getOrNull()
            ?.let { decode(it, appsCanBypass) }

    fun isValid(backup: AppConfigBackup): Boolean =
        backup.version == AppConfigBackup.CURRENT_VERSION &&
            BackupSection.offeredBy(backup).isNotEmpty() &&
            backup.hwid?.let(DeviceIdentity::isValidHwid) != false &&
            backup.settings?.let(::isValidSettingsBackup) != false &&
            backup.profiles?.let(::isValidProfilesBackup) != false &&
            backup.servers?.let { it.size <= AppConfigBackup.MAX_ENTRIES_PER_SECTION && isValidServersBackup(it) } != false &&
            backup.siteLists?.let { lists -> lists.size <= MAX_SITE_LISTS && lists.all(::isValidSiteListBackup) } != false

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
        ServerSort.fromWire(settings.serverSort) != null &&
            HomeCardPosition.fromWire(settings.homeCardPosition) != null &&
            ThemeMode.fromWire(settings.themeMode) != null &&
            Palette.fromWire(settings.palette) != null &&
            BalancerMode.fromWire(settings.balancerMode) != null &&
            settings.byeDpiSearchSni.length <= MAX_DNS_LENGTH

    private fun isValidProfilesBackup(profiles: List<ProfileBackup>): Boolean =
        profiles.size in 1..AppConfigBackup.MAX_PROFILES &&
            profiles.count { it.active } <= 1 &&
            profiles.distinctBy { it.uid }.size == profiles.size &&
            profiles.all(::isValidProfileBackup)

    private fun isValidProfileBackup(profile: ProfileBackup): Boolean =
        profile.uid.isNotBlank() && profile.uid.length <= MAX_UID_LENGTH &&
            (profile.name.isEmpty() || Profile.normalizedName(profile.name) == profile.name) &&
            (profile.mainServer == null || profile.mainGroup == null) &&
            isValidProfileSettings(profile.settings) &&
            profile.apps.size <= AppConfigBackup.MAX_ENTRIES_PER_SECTION &&
            profile.appServers.size <= AppConfigBackup.MAX_ENTRIES_PER_SECTION &&
            profile.rules.size <= AppConfigBackup.MAX_ENTRIES_PER_SECTION &&
            profile.apps.none(::isInvalidAppBackup) &&
            profile.rules.all(::isValidRuleBackup)

    private fun isValidProfileSettings(settings: ProfileSettings): Boolean =
        settings.mtu in NetworkOptions.MTU_RANGE &&
            settings.byeDpiArgs.length <= MAX_BYEDPI_ARGS_LENGTH &&
            Ipv6Mode.isKnownWire(settings.ipv6Mode) &&
            settings.dnsRemote.length <= MAX_DNS_LIST_LENGTH && DnsList.isNormalized(settings.dnsRemote, RemoteDns::normalize) &&
            settings.dnsDirect.length <= MAX_DNS_LIST_LENGTH && ServiceDns.isValidStored(settings.dnsDirect) &&
            DnsList.isNormalized(settings.byeDpiDnsAddress, ByeDpiDns::normalizeAddress) &&
            DnsTransport.isKnownWire(settings.byeDpiDnsTransport) &&
            (settings.newAppsConnectionType.isBlank() || ConnectionType.fromWire(settings.newAppsConnectionType) != null) &&
            (settings.preferredFingerprint.isBlank() || TlsFingerprint.fromWire(settings.preferredFingerprint) != null)

    private fun isValidRuleBackup(rule: RuleBackup): Boolean =
        rule.conditions.size <= AppConfigBackup.MAX_ENTRIES_PER_SECTION && rule.toRule() != null

    private fun isValidServersBackup(backups: List<ServerBackup>): Boolean {
        val linkIds = backups.map { it.toEntity() }.filter { it.isLink && it.id != 0L }.map { it.id }
        if (linkIds.size != linkIds.toSet().size) return false
        return backups.all { backup ->
            val server = backup.toEntity()
            when (val kind = server.kind) {
                is ServerKind.Link -> isValidSubscriptionUrl(backup.subscriptionUrl) && isValidServerBackup(server)
                is ServerKind.Chain -> isValidChainBackup(server, kind.chain, linkIds.toSet())
            }
        }
    }

    private fun isValidChainBackup(server: ServerEntity, chain: ProxyChain?, linkIds: Set<Long>): Boolean {
        if (chain == null || server.name.isBlank() || server.name.length > MAX_SERVER_NAME_LENGTH) return false
        return chain.isValid && chain.serverIds.all { it in linkIds }
    }

    private fun isValidServerBackup(server: ServerEntity): Boolean {
        if (server.name.isBlank() || server.name.length > MAX_SERVER_NAME_LENGTH) return false
        if (server.link.isBlank() || server.link.length > MAX_LINK_LENGTH) return false
        if (server.outboundJson.isBlank() || server.outboundJson.length > MAX_OUTBOUND_LENGTH) return false

        val parsed = LinkParser.parse(server.link) ?: return false
        if (parsed.protocol.wire != server.type) return false
        val address = parsed.protocol.handler.server(parsed.proxy) ?: return false
        return address.host.isNotBlank() && address.port in 1..65535
    }

    private fun isValidSubscriptionUrl(value: String): Boolean {
        if (value.isBlank()) return true
        if (value.length > MAX_LINK_LENGTH) return false
        val url = absoluteUrl(value) ?: return false
        return url.scheme in setOf("http", "https") && url.host.isNotBlank()
    }
}
