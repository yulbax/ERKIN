package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.vpn.connections.AddressActivity
import io.github.yulbax.erkin.vpn.connections.HostActivity
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues

enum class RuleReach {
    NONE,
    ALL_APPS,
    THIS_APP;

    val offersRules: Boolean get() = this != NONE
}

sealed interface RuleScope {
    val value: String

    data class Address(override val value: String) : RuleScope

    data class Site(override val value: String) : RuleScope
}

sealed interface HostAction {
    data class AddRule(val scope: RuleScope) : HostAction

    data class CopyAddress(val address: String) : HostAction

    data class CopySite(val site: String) : HostAction
}

object HostActions {
    fun of(host: HostActivity, rules: Boolean): List<HostAction> {
        val single = host.single?.name
        return actions(single, host.host.takeUnless { RuleValues.isIpAddress(it) || it == single }, rules)
    }

    fun of(address: AddressActivity, rules: Boolean): List<HostAction> = actions(address.name, null, rules)

    fun ruleDraft(host: HostActivity, scope: RuleScope, app: ConnectionApp): RoutingRule {
        val match = when {
            RuleValues.isIpAddress(scope.value) -> RuleMatch.IP_CIDR
            scope is RuleScope.Site -> RuleMatch.DOMAIN_SUFFIX
            else -> RuleMatch.DOMAIN
        }
        val target = if (host.blocked) RuleTarget.DIRECT else RuleTarget.of(host.route.channel) ?: RuleTarget.DIRECT
        return RoutingRule(
            conditions = listOf(RuleCondition(match, scope.value)),
            target = target,
            serverId = host.route.serverId.takeIf { target == RuleTarget.VPN },
            app = app.ruleApp.takeIf { app.ruleReach == RuleReach.THIS_APP }
        )
    }

    private fun actions(address: String?, site: String?, rules: Boolean): List<HostAction> = buildList {
        if (rules) {
            address?.let { add(HostAction.AddRule(RuleScope.Address(it))) }
            site?.let { add(HostAction.AddRule(RuleScope.Site(it))) }
        }
        address?.let { add(HostAction.CopyAddress(it)) }
        if (address == null) site?.let { add(HostAction.CopySite(it)) }
    }
}
