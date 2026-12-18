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
import io.github.yulbax.erkin.data.server.AppliedSubscriptionRules
import io.github.yulbax.erkin.data.server.ManagedList
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoInventory
import io.github.yulbax.erkin.rulelist.InstalledRuleList
import io.github.yulbax.erkin.vpn.core.AppliedRule
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RulePart
import io.github.yulbax.erkin.vpn.core.RuleSource
import io.github.yulbax.erkin.vpn.core.BYEDPI_PROXY_TAG
import io.github.yulbax.erkin.vpn.core.EngineBalancer
import io.github.yulbax.erkin.vpn.core.EngineConfig
import io.github.yulbax.erkin.vpn.core.EngineProxy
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
    val vpnActive: Boolean,
    val pending: PendingDownloads = PendingDownloads()
) {
    val isClosed: Boolean get() = engineConfig.loading

    fun closed(): AppliedConfig = copy(
        engineConfig = engineConfig.copy(
            loading = true,
            rules = emptyList(),
            subscriptionRules = null
        ),
        listVersions = emptyMap()
    )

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
        geo: GeoInventory = GeoInventory(),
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
        val routed = RoutedApps.from(channels.filterValues(inputs.profile::isOwn), hasServers)
        val ownRules = inputs.profile.rules.mapNotNull { it.toRule() }.map { it to RuleSource.of(it, inputs.catalog) }
        val lists = ownRules.flatMap { (_, sources) -> sources.filterIsInstance<RuleSource.Listed>().map { it.url } }.distinct()
            .mapNotNull { url -> ruleLists(url)?.let { url to it } }.toMap()
        val missing = { source: RuleSource -> isMissing(source, lists, geo) }
        val (waiting, ready) = ownRules.partition { (_, sources) -> sources.any(missing) }
        val applied = ready.mapNotNull { (rule, sources) -> applied(rule, sources, lists, geo) }
        val rules = applied.map { it.rule }
        val subscription = inputs.subscriptionRules?.takeIf { hasServers }
        val subscriptionLists = subscription?.rules?.managedLists.orEmpty()
        val managed = subscriptionLists
            .mapNotNull { list -> ruleLists(list.url)?.takeIf { list.kind in it.kinds }?.let { list to it } }.toMap()
        val appliedSubscription = subscription?.available({ it in managed }, geo::has)
        val pending = pendingOf(waiting, missing, subscriptionLists.filterNot { it in managed }.toSet(), subscription, inputs, geo)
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
                rules = applied,
                vpnTargets = vpnTargets,
                directPackages = routed.directPackages,
                blockedPackages = routed.blockedPackages,
                serverTags = bound.keys.associateWith(ProxyTag::of),
                bypassPackages = routed.bypassPackages,
                newApps = newApps,
                subscriptionRules = appliedSubscription,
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
                    appliedSubscription?.rules?.rules?.any { it.target == SubscriptionTarget.VPN } == true)),
            pending = pending
        )
    }

    private fun isMissing(source: RuleSource, lists: Map<String, InstalledRuleList>, geo: GeoInventory): Boolean = when (source) {
        is RuleSource.Listed -> lists[source.url]?.let { source.kind == null || source.kind in it.kinds } != true
        is RuleSource.Geo -> source.need?.let { !geo.installed(it.base) } == true
        is RuleSource.Plain -> false
    }

    private fun applied(rule: RoutingRule, sources: List<RuleSource>, lists: Map<String, InstalledRuleList>, geo: GeoInventory): AppliedRule? {
        val parts = sources.mapNotNull { source ->
            when (source) {
                is RuleSource.Listed -> lists[source.url]?.kinds.orEmpty().filterTo(HashSet()) { source.kind == null || it == source.kind }
                    .takeIf { it.isNotEmpty() }?.let { RulePart.Listed(source.url, it) }
                is RuleSource.Geo -> source.need?.takeIf(geo::has)?.let { RulePart.Geo(source.type, source.code) }
                is RuleSource.Plain -> RulePart.Plain(source.match, source.value)
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.let { AppliedRule(rule, it) }
    }

    private fun pendingRule(rule: RoutingRule, catalog: Catalog): PendingRule? = when (rule.match) {
        RuleMatch.RULE_SET -> PendingRule.RuleList(rule.value)
        RuleMatch.COUNTRY -> PendingRule.Country(rule.value)
        RuleMatch.GEOSITE -> PendingRule.GeoCode(GeoBase.SITE, rule.value)
        RuleMatch.GEOIP -> PendingRule.GeoCode(GeoBase.IP, rule.value)
        RuleMatch.CATALOG -> PendingRule.CatalogSet(catalog.ruleSet(rule.value)?.name ?: rule.value)
        RuleMatch.DOMAIN_SUFFIX, RuleMatch.DOMAIN, RuleMatch.DOMAIN_KEYWORD, RuleMatch.IP_CIDR -> null
    }

    private fun pendingOf(
        waiting: List<Pair<RoutingRule, List<RuleSource>>>,
        missing: (RuleSource) -> Boolean,
        missingManaged: Set<ManagedList>,
        subscription: AppliedSubscriptionRules?,
        inputs: SessionInputs,
        geo: GeoInventory
    ): PendingDownloads {
        val sources = waiting.flatMap { it.second }.filter(missing)
        val listed = sources.filterIsInstance<RuleSource.Listed>()
        val subscriptionBases = geo.missing(subscription?.rules?.geoNeeds.orEmpty())
        val subscriptionWaits = missingManaged.isNotEmpty() || subscriptionBases.isNotEmpty()
        return PendingDownloads(
            lists = listed.filter { it.kind == null }.mapTo(LinkedHashSet()) { it.url },
            managed = listed.mapNotNullTo(LinkedHashSet()) { source -> source.kind?.let { ManagedList(source.url, it) } } + missingManaged,
            bases = geo.missing(sources.filterIsInstance<RuleSource.Geo>().mapNotNull { it.need }) + subscriptionBases,
            rules = waiting.mapNotNull { (rule, _) -> pendingRule(rule, inputs.catalog) }.distinct() +
                listOfNotNull(PendingRule.Subscription(inputs.mainGroup?.displayName.orEmpty()).takeIf { subscriptionWaits })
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
