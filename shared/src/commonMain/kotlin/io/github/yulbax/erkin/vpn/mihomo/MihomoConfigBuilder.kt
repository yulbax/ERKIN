package io.github.yulbax.erkin.vpn.mihomo

import at.asitplus.cidre.IpNetwork
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.isExecutablePath
import io.github.yulbax.erkin.data.server.SubscriptionRule
import io.github.yulbax.erkin.data.server.SubscriptionRules
import io.github.yulbax.erkin.data.server.SubscriptionTarget
import io.github.yulbax.erkin.vpn.ProbeUrls
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.BYEDPI_PROXY_TAG
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.core.BuiltInOutbound
import io.github.yulbax.erkin.vpn.core.EngineConfig
import io.github.yulbax.erkin.vpn.core.EngineProxy
import io.github.yulbax.erkin.vpn.core.EngineRequirement
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.PrivateNetworks
import io.github.yulbax.erkin.vpn.core.RemoteDns
import io.github.yulbax.erkin.vpn.core.AppliedRule
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RulePart
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

sealed interface SystemDns {
    data object Local : SystemDns
    data class Server(val address: String) : SystemDns
    data class Tls(val host: String) : SystemDns
    data object Unknown : SystemDns
}

object DesktopTun {
    const val INET4 = "172.19.0.1/30"
    const val INET6 = "fdfe:dcba:9876::1/126"
    val networks: List<IpNetwork<*, *>> = listOf(INET4, INET6).map { IpNetwork(it, strict = false) }
}

data class ProbeInbound(val port: Int, val username: String, val password: String)

enum class DesktopOs(private val replacedExecutableSuffix: String?, val inheritsChannels: Boolean) {
    WINDOWS(null, inheritsChannels = false),
    LINUX(" (deleted)", inheritsChannels = true);

    fun processIds(app: String): List<String> = listOfNotNull(app, replacedExecutableSuffix?.let { app + it })
}

sealed interface MihomoPlatform {
    fun processIds(app: String): List<String>

    data class Android(val systemDns: SystemDns = SystemDns.Local) : MihomoPlatform {
        override fun processIds(app: String): List<String> = listOf(app)
    }

    data class Desktop(
        val os: DesktopOs,
        val directProcesses: List<String>,
        val systemDns: SystemDns = SystemDns.Local,
        val byeDpiProbePort: Int? = null
    ) : MihomoPlatform {
        override fun processIds(app: String): List<String> = os.processIds(app)
    }
}

object MihomoConfigBuilder {

    const val BYEDPI_PROXY = BYEDPI_PROXY_TAG
    const val DESKTOP_INTERFACE_NAME = "ERKIN"
    private const val TUN_STACK = "gvisor"
    private val DIRECT = BuiltInOutbound.DIRECT.tag
    private val REJECT = BuiltInOutbound.REJECT.tag
    const val PROBE_LISTENER = "probe-in"
    const val BYEDPI_PROBE_LISTENER = "byedpi-probe-in"
    private const val PROCESS_NAME = "PROCESS-NAME"
    private const val PROCESS_PATH = "PROCESS-PATH"
    private const val PROCESS_PATH_WILDCARD = "PROCESS-PATH-WILDCARD"
    private const val WILDCARD = '*'
    private const val FAKE_IP_RANGE = "198.18.0.1/16"
    private const val SYSTEM_NAMESERVER = "system://"
    private const val PROXY_SERVER_FALLBACK = "erkin-proxy-server-fallback"
    private const val RULE_LIST_FORMAT = "mrs"
    private const val BALANCER_CHECK_INTERVAL_S = 60
    private const val FASTEST_TOLERANCE_MS = 50
    private val SERVERLESS_TARGETS = setOf(DIRECT, REJECT, BYEDPI_PROXY)
    private val BLOCK_QUIC_RULE = "AND,((NETWORK,UDP),(DST-PORT,443)),$REJECT"
    private val LOCAL_DOMAINS = listOf("+.lan", "+.local", "+.localdomain", "+.home.arpa", "+.internal", "localhost")
    private val CONNECTIVITY_CHECK_DOMAINS = listOf("+.msftncsi.com", "+.msftconnecttest.com")

    private val json = Json { prettyPrint = false }

    fun build(engine: EngineConfig, probe: ProbeInbound, platform: MihomoPlatform = MihomoPlatform.Android()): String {
        val proxies = engine.proxies
        val activeProxyTag = engine.activeProxyTag
        val byeDpiPackages = engine.byeDpiPackages
        val vpnPackages = engine.vpnPackages
        val byeDpiPort = engine.byeDpiSocksPort
        val options = engine.network
        val directPaths = engine.directPaths
        val rules = engine.rules.filterNot { it.rule.app?.isBlank() == true }
        val probePort = probe.port
        val probeUser = probe.username
        val probePass = probe.password
        val balancer = engine.balancer
        val mainTag = balancer?.tag ?: (proxies.firstOrNull { it.tag == activeProxyTag } ?: proxies.firstOrNull())?.tag
        val vpnTarget = mainTag ?: DIRECT
        val mainExits = balancer?.members?.toSet() ?: setOfNotNull(mainTag)
        val exits = proxies.filter { it.tag in mainExits || it.tag in engine.vpnTargets.values || it.tag in engine.serverTags.values }
        val ipv6 = options.ipv6Mode.ipv6Enabled && exits.none { EngineRequirement.IPV4_ONLY in it.sessionRequirements }
        val vpnTargetOf = { app: String -> engine.vpnTargets[app] ?: vpnTarget }
        val desktop = platform as? MihomoPlatform.Desktop
        val ruleTarget = { rule: RoutingRule ->
            when (rule.target) {
                RuleTarget.VPN -> rule.serverId?.let(engine.serverTags::get) ?: mainTag ?: REJECT
                RuleTarget.BYEDPI -> BYEDPI_PROXY
                RuleTarget.DIRECT -> DIRECT
                RuleTarget.BLOCK -> REJECT
            }
        }
        val byeDpiProbePort = desktop?.byeDpiProbePort?.takeIf { engine.usesByeDpi }
        val defaultTarget = when (engine.newApps) {
            ConnectionType.VPN -> vpnTarget
            ConnectionType.BYEDPI -> BYEDPI_PROXY
            ConnectionType.DIRECT -> DIRECT
            ConnectionType.BYPASS -> if (desktop != null) DIRECT else REJECT
            ConnectionType.BLOCK -> REJECT
        }
        val systemDns = when (platform) {
            is MihomoPlatform.Android -> platform.systemDns
            is MihomoPlatform.Desktop -> platform.systemDns
        }
        val systemNameserver = when (systemDns) {
            SystemDns.Local -> SYSTEM_NAMESERVER
            is SystemDns.Server -> systemDns.address
            is SystemDns.Tls -> "tls://${systemDns.host}"
            SystemDns.Unknown -> null
        }
        val serviceNameservers = options.serviceDns.nameservers()
        val directNameservers = systemNameserver?.let(::listOf) ?: serviceNameservers
        val proxyServerFallback = systemNameserver.takeIf { options.serviceDns.system }
        val remoteNameservers = options.dnsRemote.mapNotNull(RemoteDns::nameserver).ifEmpty { RemoteDns.DEFAULT.mapNotNull(RemoteDns::nameserver) }
        val chainedServerNames = proxies.mapNotNull { proxy ->
            proxy.dialerProxy?.let { via -> proxy.serverName()?.let { it to via } }
        }.toMap()

        val config = buildJsonObject {
            put("mode", "rule")
            put("log-level", "warning")
            put("ipv6", ipv6)
            put("find-process-mode", "always")
            proxyServerFallback?.let { putJsonArray(PROXY_SERVER_FALLBACK) { add(it) } }
            if (desktop != null) {
                putJsonObject("tun") {
                    put("enable", true)
                    put("stack", TUN_STACK)
                    put("device", DESKTOP_INTERFACE_NAME)
                    put("auto-route", true)
                    put("strict-route", true)
                    put("auto-detect-interface", true)
                    put("mtu", options.mtu)
                    putJsonArray("dns-hijack") { add("any:53") }
                    putJsonArray("inet4-address") { add(DesktopTun.INET4) }
                    if (ipv6) putJsonArray("inet6-address") { add(DesktopTun.INET6) }
                }
            }
            putJsonObject("dns") {
                put("enable", true)
                put("ipv6", ipv6)
                put("enhanced-mode", "fake-ip")
                put("fake-ip-range", FAKE_IP_RANGE)
                putJsonArray("fake-ip-filter") { (LOCAL_DOMAINS + CONNECTIVITY_CHECK_DOMAINS).forEach { add(it) } }
                putJsonArray("default-nameserver") { serviceNameservers.forEach { add(it) } }
                putJsonArray("proxy-server-nameserver") { serviceNameservers.forEach { add(it) } }
                putJsonArray("nameserver") { remoteNameservers.forEach { remote -> add(mainTag?.let { "$remote#$it" } ?: remote) } }
                putJsonArray("direct-nameserver") { directNameservers.forEach { add(it) } }
                putJsonObject("nameserver-policy") {
                    putJsonArray(LOCAL_DOMAINS.joinToString(",")) { directNameservers.forEach { add(it) } }
                    chainedServerNames.forEach { (name, via) ->
                        putJsonArray(name) { remoteNameservers.forEach { add("$it#$via") } }
                    }
                }
            }
            if (options.sniff) {
                putJsonObject("sniffer") {
                    put("enable", true)
                    put("override-destination", false)
                    put("parse-pure-ip", true)
                    putJsonObject("sniff") {
                        putJsonObject("TLS") { putJsonArray("ports") { add("443"); add("8443") } }
                        putJsonObject("HTTP") { putJsonArray("ports") { add("80"); add("8080-8880") } }
                        putJsonObject("QUIC") { putJsonArray("ports") { add("443"); add("8443") } }
                    }
                }
            }
            putJsonArray("listeners") {
                add(buildJsonObject {
                    put("name", PROBE_LISTENER)
                    put("type", "socks")
                    put("listen", "127.0.0.1")
                    put("port", probePort)
                    put("udp", true)
                    putJsonArray("users") {
                        add(buildJsonObject {
                            put("username", probeUser)
                            put("password", probePass)
                        })
                    }
                })
                if (byeDpiProbePort != null) {
                    add(buildJsonObject {
                        put("name", BYEDPI_PROBE_LISTENER)
                        put("type", "socks")
                        put("listen", "127.0.0.1")
                        put("port", byeDpiProbePort)
                        put("udp", true)
                    })
                }
            }
            putJsonArray("proxies") {
                proxies.mapNotNull { MihomoProxy.of(it, options.preferredFingerprint) }.forEach { add(it) }
                add(byeDpiProxy(byeDpiPort))
            }
            balancer?.let { group ->
                putJsonArray("proxy-groups") {
                    add(buildJsonObject {
                        put("name", group.tag)
                        putBalancerMode(group.mode)
                        putJsonArray("proxies") { group.members.forEach { add(it) } }
                        put("url", ProbeUrls.VPN)
                        put("interval", BALANCER_CHECK_INTERVAL_S)
                        put("timeout", ServerProbePolicy.TIMEOUT.inWholeMilliseconds)
                        put("lazy", false)
                    })
                }
            }
            val lists = rules.takeUnless { engine.loading }.orEmpty()
                .flatMap { applied -> applied.parts.filterIsInstance<RulePart.Listed>().flatMap { it.providers } }.distinct()
            val subscription = engine.subscriptionRules.takeUnless { engine.loading }
            if (lists.isNotEmpty() || subscription?.rules?.providers?.isNotEmpty() == true) {
                putJsonObject("rule-providers") {
                    subscription?.let { applied ->
                        applied.rules.providers.forEach { provider ->
                            val name = SubscriptionRules.providerName(applied.groupId, provider.name)
                            when (val list = provider.managed) {
                                null -> put(name, provider.definition)
                                else -> putJsonObject(name) { putFileProvider(list.url, list.kind) }
                            }
                        }
                    }
                    lists.forEach { (url, kind) ->
                        putJsonObject(RuleLists.providerName(url, kind)) { putFileProvider(url, kind) }
                    }
                }
            }
            putJsonArray("rules") {
                add("IN-NAME,$PROBE_LISTENER,$vpnTarget")
                if (byeDpiProbePort != null) add("IN-NAME,$BYEDPI_PROBE_LISTENER,$BYEDPI_PROXY")
                desktop?.directProcesses?.forEach { name -> platform.processIds(name).forEach { add("$PROCESS_NAME,$it,$DIRECT") } }
                if (engine.loading) {
                    add("MATCH,$REJECT")
                    return@putJsonArray
                }
                if (desktop != null) processChannels(listOf(engine.bypassPackages to { DIRECT }), platform)
                val blocked = engine.blockedPackages.toSet()
                val (blockedAppRules, listedRules) = rules.partition { it.rule.app in blocked }
                engine.blockedPackages.forEach { app ->
                    blockedAppRules.filter { it.rule.app == app }.forEach { rule -> addRule(rule, ruleTarget(rule.rule), platform) }
                    appMatches(app, platform).forEach { add("$it,$REJECT") }
                }
                if (options.bypassLan) PrivateNetworks.CIDRS.forEach { add("IP-CIDR,$it,$DIRECT,no-resolve") }
                if (options.blockQuic) add(BLOCK_QUIC_RULE)
                listedRules.forEach { rule -> addRule(rule, ruleTarget(rule.rule), platform) }
                subscription?.let { applied ->
                    applied.rules.rules.forEach { rule ->
                        val target = when (rule.target) {
                            SubscriptionTarget.VPN -> vpnTarget
                            SubscriptionTarget.DIRECT -> DIRECT
                            SubscriptionTarget.BLOCK -> REJECT
                        }
                        val condition = rule.conditionWith { SubscriptionRules.providerName(applied.groupId, it) }
                        addRoute(condition, target, rule.options)
                    }
                }
                if (desktop != null) {
                    processChannels(
                        listOf(
                            byeDpiPackages to { BYEDPI_PROXY },
                            vpnPackages to vpnTargetOf,
                            (directPaths + engine.directPackages).distinct() to { DIRECT }
                        ),
                        platform
                    )
                } else {
                    processRules(PROCESS_NAME, byeDpiPackages, platform) { BYEDPI_PROXY }
                    processRules(PROCESS_NAME, vpnPackages, platform, vpnTargetOf)
                    processRules(PROCESS_NAME, engine.directPackages, platform) { DIRECT }
                }
                addRoute("MATCH", defaultTarget)
            }
        }
        return json.encodeToString(JsonObject.serializer(), config)
    }

    private fun JsonObjectBuilder.putFileProvider(url: String, kind: RuleSetKind) {
        put("type", "file")
        put("behavior", kind.behavior)
        put("format", RULE_LIST_FORMAT)
        put("path", RuleLists.path(url, kind))
    }

    private fun JsonArrayBuilder.addRoute(condition: String, target: String, options: List<String> = emptyList()) {
        val udpFallback = REJECT.takeIf { target !in SERVERLESS_TARGETS }
        listOfNotNull(target, udpFallback).forEach { outbound ->
            add((listOf(condition, outbound) + options).joinToString(SubscriptionRule.TOKEN_SEPARATOR))
        }
    }

    private fun JsonArrayBuilder.addRule(
        applied: AppliedRule,
        target: String,
        platform: MihomoPlatform
    ) {
        val app = applied.rule.app
        applied.conditions.forEach { condition ->
            if (app == null) {
                addRoute(condition, target)
            } else {
                addRoute("AND,(${appCondition(app, platform)},($condition))", target)
            }
        }
    }

    fun proxiesForTest(proxies: List<EngineProxy>, options: NetworkOptions = NetworkOptions(), byeDpiPort: Int? = null): String =
        json.encodeToString(
            JsonArray.serializer(),
            JsonArray(proxies.mapNotNull { MihomoProxy.of(it, options.preferredFingerprint) } + listOfNotNull(byeDpiPort?.let(::byeDpiProxy)))
        )

    private fun EngineProxy.serverName(): String? {
        val descriptor = runCatching { Json.parseToJsonElement(descriptor) as? JsonObject }.getOrNull() ?: return null
        val server = (descriptor["server"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()
        return server?.takeIf { it.isNotEmpty() && !RuleValues.isIpAddress(it) }
    }

    private fun byeDpiProxy(port: Int) = buildJsonObject {
        put("name", BYEDPI_PROXY)
        put("type", "socks5")
        put("server", "127.0.0.1")
        put("port", port)
        put("udp", true)
    }

    private fun appMatches(app: String, platform: MihomoPlatform): List<String> {
        val types = when {
            WILDCARD in app -> listOf(PROCESS_PATH_WILDCARD)
            !isExecutablePath(app) -> listOf(PROCESS_NAME)
            else -> listOf(PROCESS_PATH)
        }
        return types.flatMap { type -> platform.processIds(app).map { "$type,$it" } }
    }

    private fun appCondition(app: String, platform: MihomoPlatform): String {
        val matches = appMatches(app, platform).map { "($it)" }
        return matches.singleOrNull() ?: "(OR,(${matches.joinToString(",")}))"
    }

    private fun JsonArrayBuilder.processChannels(channels: List<Pair<List<String>, (String) -> String>>, platform: MihomoPlatform) {
        channels.forEach { (apps, target) -> processRules(PROCESS_PATH, apps.filter(::isExecutablePath), platform, target) }
        channels.forEach { (apps, target) -> processRules(PROCESS_NAME, apps.filterNot(::isExecutablePath), platform, target) }
    }

    private fun JsonArrayBuilder.processRules(
        type: String,
        apps: List<String>,
        platform: MihomoPlatform,
        target: (String) -> String
    ) {
        apps.forEach { app ->
            val kind = if (WILDCARD in app && type == PROCESS_PATH) PROCESS_PATH_WILDCARD else type
            platform.processIds(app).forEach { addRoute("$kind,$it", target(app)) }
        }
    }

    private fun JsonObjectBuilder.putBalancerMode(mode: BalancerMode) {
        when (mode) {
            BalancerMode.BY_SITE -> {
                put("type", "load-balance")
                put("strategy", "consistent-hashing")
            }
            BalancerMode.ROUND_ROBIN -> {
                put("type", "load-balance")
                put("strategy", "round-robin")
            }
            BalancerMode.FASTEST -> {
                put("type", "url-test")
                put("tolerance", FASTEST_TOLERANCE_MS)
            }
            BalancerMode.IN_ORDER -> put("type", "fallback")
        }
    }
}
