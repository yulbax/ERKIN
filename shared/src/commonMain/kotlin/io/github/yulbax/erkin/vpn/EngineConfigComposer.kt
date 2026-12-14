package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.RoutedApps
import io.github.yulbax.erkin.data.carriesTraffic
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.data.server.ServerKind
import io.github.yulbax.erkin.data.server.SubscriptionTarget
import io.github.yulbax.erkin.data.server.isLink
import io.github.yulbax.erkin.data.server.kind
import io.github.yulbax.erkin.data.server.runnableIn
import io.github.yulbax.erkin.rulelist.InstalledRuleList
import io.github.yulbax.erkin.vpn.core.BYEDPI_PROXY_TAG
import io.github.yulbax.erkin.vpn.core.EngineBalancer
import io.github.yulbax.erkin.vpn.core.EngineConfig
import io.github.yulbax.erkin.vpn.core.EngineProxy
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleTarget

sealed interface ProxyRef {
    data class Server(val id: Long) : ProxyRef

    data class Hop(val chainId: Long, val index: Int) : ProxyRef
}

object ProxyTag {
    private const val PREFIX = "p"
    private const val HOP = 'h'
    private const val GROUP = "g"

    fun of(serverId: Long): String = "$PREFIX$serverId"

    fun hop(chainId: Long, index: Int): String = "${of(chainId)}$HOP$index"

    fun group(groupId: Long): String = "$GROUP$groupId"

    fun parse(tag: String): ProxyRef? {
        val body = tag.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX) ?: return null
        if (HOP !in body) return body.toLongOrNull()?.let(ProxyRef::Server)
        val chainId = body.substringBefore(HOP).toLongOrNull() ?: return null
        val index = body.substringAfter(HOP).toIntOrNull() ?: return null
        return ProxyRef.Hop(chainId, index)
    }

    fun serverId(tag: String): Long? = (parse(tag) as? ProxyRef.Server)?.id
}

data class AppliedConfig(
    val engineConfig: EngineConfig,
    val listVersions: Map<String, Long>,
    val configName: String,
    val vpnActive: Boolean
) {
    val selectedTag: String get() = engineConfig.activeProxyTag
    val needsByeDpi: Boolean get() = engineConfig.usesByeDpi

    fun runsDifferentlyFrom(other: AppliedConfig): Boolean =
        engineConfig != other.engineConfig || listVersions != other.listVersions
}

object EngineConfigComposer {

    fun compose(
        inputs: SessionInputs,
        ownPackage: String,
        byeDpiPort: Int,
        ruleLists: (String) -> InstalledRuleList? = { null }
    ): AppliedConfig {
        val selected = inputs.main.server
        if (selected == null && inputs.servers.isNotEmpty()) fail(VpnFailure.NoServerSelected)
        val newApps = inputs.profile.newApps
        val hasServers = selected != null
        val channels = inputs.profile.channels - ownPackage
        val everyApp = RoutedApps.from(channels, hasServers)
        if (everyApp.isEmpty && !newApps.carriesTraffic(hasServers)) {
            fail(if (selected == null) VpnFailure.NoServers else VpnFailure.NoRoutedApps)
        }
        val routed = RoutedApps.from(channels.filterValues { it.isOwn(newApps) }, hasServers)
        val ownRules = inputs.profile.rules.mapNotNull { it.toRule() }
        val lists = ownRules.mapNotNull(RuleLists::url).distinct()
            .mapNotNull { url -> ruleLists(url)?.let { url to it } }.toMap()
        val rules = ownRules.filter { rule -> RuleLists.url(rule)?.let { it in lists } ?: true }
        val subscription = inputs.subscriptionRules?.takeIf { hasServers }
        val managed = subscription?.rules?.managedLists.orEmpty()
            .mapNotNull { list -> ruleLists(list.url)?.takeIf { list.kind in it.kinds }?.let { list to it } }.toMap()
        val applied = subscription?.available { it in managed }
        val whole = (inputs.main as? MainServer.Whole)?.group
        val members = whole?.let { inputs.servers.runnableIn(it.id) }
        val balancer = members?.let {
            EngineBalancer(ProxyTag.group(whole.id), it.map { member -> ProxyTag.of(member.id) }, inputs.balancerMode)
        }
        val mains = members?.map { proxiesFor(it, inputs.servers) }
            ?: listOfNotNull(selected?.let { proxiesFor(it, inputs.servers) })
        val active = mains.flatten()
        val boundIds = channels.values.filter { it.type == ConnectionType.VPN }.mapNotNull { it.serverId } +
            rules.filter { it.target == RuleTarget.VPN }.mapNotNull { it.serverId }
        val bound = boundServers(boundIds, selected?.takeIf { balancer == null }, hasServers, inputs.servers)
        val proxies = (active + bound.values.flatten()).distinctBy { it.tag }
        val vpnTargets = channels.mapNotNull { (app, channel) ->
            channel.serverId?.takeIf { it in bound }?.let { app to ProxyTag.of(it) }
        }.toMap()

        return AppliedConfig(
            engineConfig = EngineConfig(
                proxies = proxies,
                activeProxyTag = balancer?.tag ?: selected?.let { ProxyTag.of(it.id) }.orEmpty(),
                byeDpiPackages = routed.byeDpiPackages,
                vpnPackages = routed.vpnPackages,
                tunneledPackages = routed.tunneledPackages,
                byeDpiSocksPort = byeDpiPort,
                network = inputs.profile.network,
                directPaths = routed.directPaths,
                rules = rules,
                ruleLists = lists.mapValues { it.value.kinds },
                vpnTargets = vpnTargets,
                directPackages = routed.directPackages,
                blockedPackages = routed.blockedPackages,
                serverTags = bound.keys.associateWith(ProxyTag::of),
                bypassPackages = routed.bypassPackages,
                newApps = newApps,
                subscriptionRules = applied,
                balancer = balancer
            ),
            listVersions = lists.mapValues { it.value.updatedAt } + managed.entries.associate { (list, installed) -> list.url to installed.updatedAt },
            configName = balancer?.let { whole.displayName } ?: selected?.name?.ifBlank { "(unnamed)" } ?: when {
                everyApp.hasByeDpi || newApps == ConnectionType.BYEDPI -> "(ByeDPI only)"
                everyApp.hasBlocked -> "(Block only)"
                else -> "(Direct only)"
            },
            vpnActive = everyApp.hasVpn ||
                (hasServers && (newApps == ConnectionType.VPN || rules.any { it.target == RuleTarget.VPN } ||
                    applied?.rules?.rules?.any { it.target == SubscriptionTarget.VPN } == true))
        )
    }

    private fun boundServers(
        serverIds: List<Long>,
        main: ServerEntity?,
        hasServers: Boolean,
        servers: List<ServerEntity>
    ): Map<Long, List<EngineProxy>> {
        if (!hasServers) return emptyMap()
        return serverIds.asSequence()
            .filter { it != main?.id }
            .distinct()
            .mapNotNull { id -> servers.firstOrNull { it.id == id } }
            .mapNotNull { server -> runCatching { proxiesFor(server, servers) }.getOrNull()?.let { server.id to it } }
            .toMap()
    }

    fun proxiesFor(selected: ServerEntity, servers: List<ServerEntity>): List<EngineProxy> =
        when (val kind = selected.kind) {
            is ServerKind.Link -> listOf(selected.engineProxy())
            is ServerKind.Chain -> chainProxies(selected, kind.chain ?: fail(VpnFailure.BrokenChain(selected.name)), servers)
        }

    private fun chainProxies(selected: ServerEntity, chain: ProxyChain, servers: List<ServerEntity>): List<EngineProxy> {
        if (!chain.isValid) fail(VpnFailure.BrokenChain(selected.name))
        fun server(id: Long) = servers.firstOrNull { it.id == id && it.isLink } ?: fail(VpnFailure.ChainServerRemoved(selected.name))
        val proxies = mutableListOf<EngineProxy>()
        var dialer: String? = null
        chain.hops.forEachIndexed { index, hop ->
            dialer = when (hop) {
                ChainEntry.ByeDpi -> BYEDPI_PROXY_TAG
                is ChainEntry.Server -> server(hop.serverId).engineProxy()
                    .copy(tag = ProxyTag.hop(selected.id, index), dialerProxy = dialer).also(proxies::add).tag
            }
        }
        proxies += server(chain.exitId).engineProxy().copy(tag = ProxyTag.of(selected.id), dialerProxy = dialer)
        return proxies
    }

    fun ServerEntity.engineProxy(): EngineProxy =
        protocol?.engineProxy(ProxyTag.of(id), outboundJson) ?: EngineProxy(ProxyTag.of(id), outboundJson)
}
