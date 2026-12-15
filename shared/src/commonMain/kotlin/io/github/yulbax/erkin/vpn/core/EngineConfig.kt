package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.server.AppliedSubscriptionRules

data class EngineConfig(
    val proxies: List<EngineProxy>,
    val activeProxyTag: String,
    val byeDpiPackages: List<String>,
    val vpnPackages: List<String>,
    val tunneledPackages: List<String>,
    val byeDpiSocksPort: Int,
    val network: NetworkOptions,
    val directPaths: List<String> = emptyList(),
    val rules: List<RoutingRule> = emptyList(),
    val ruleLists: Map<String, Set<RuleSetKind>> = emptyMap(),
    val vpnTargets: Map<String, String> = emptyMap(),
    val directPackages: List<String> = emptyList(),
    val blockedPackages: List<String> = emptyList(),
    val serverTags: Map<Long, String> = emptyMap(),
    val bypassPackages: List<String> = emptyList(),
    val newApps: ConnectionType = ConnectionType.BYPASS,
    val subscriptionRules: AppliedSubscriptionRules? = null,
    val balancer: EngineBalancer? = null,
    val countrySites: Map<String, String> = emptyMap(),
    val loading: Boolean = false
) {
    val tunnelsEveryApp: Boolean get() = newApps != ConnectionType.BYPASS

    val ruledApps: List<String> get() = (tunneledPackages + bypassPackages + directPaths).distinct()

    val usesByeDpi: Boolean
        get() = byeDpiPackages.isNotEmpty() ||
            newApps == ConnectionType.BYEDPI ||
            rules.any { it.target == RuleTarget.BYEDPI } ||
            proxies.any { it.dialerProxy == BYEDPI_PROXY_TAG }
}

data class EngineBalancer(val tag: String, val members: List<String>, val mode: BalancerMode = BalancerMode.DEFAULT)

enum class BalancerMode(val wire: String) {
    BY_SITE("site"),
    ROUND_ROBIN("round-robin"),
    FASTEST("fastest"),
    IN_ORDER("order");

    companion object {
        val DEFAULT = BY_SITE

        fun fromWire(wire: String): BalancerMode? = entries.firstOrNull { it.wire == wire }
    }
}

data class EngineProxy(
    val tag: String,
    val descriptor: String,
    val requirements: Set<EngineRequirement> = emptySet(),
    val dialerProxy: String? = null
) {
    val sessionRequirements: Set<EngineRequirement>
        get() = requirements.filterTo(mutableSetOf()) { it.sessionWide }
}

const val BYEDPI_PROXY_TAG = "byedpi"

enum class BuiltInOutbound(val tag: String) {
    DIRECT("DIRECT"),
    REJECT("REJECT"),
    BYEDPI(BYEDPI_PROXY_TAG);

    companion object {
        fun fromTag(tag: String): BuiltInOutbound? = entries.firstOrNull { it.tag == tag }
    }
}

enum class EngineRequirement(val sessionWide: Boolean) {
    TLS_FINGERPRINT(sessionWide = false),
    IPV4_ONLY(sessionWide = true)
}
