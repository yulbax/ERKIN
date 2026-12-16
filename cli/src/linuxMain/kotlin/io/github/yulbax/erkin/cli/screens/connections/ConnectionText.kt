package io.github.yulbax.erkin.cli.screens.connections

import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.formatBytes
import io.github.yulbax.erkin.cli.screens.rules.ruleValueName
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.ConnectionApp
import io.github.yulbax.erkin.ui.viewmodel.HostAction
import io.github.yulbax.erkin.ui.viewmodel.RuleScope
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.connections.ConnectionRoute
import io.github.yulbax.erkin.vpn.connections.HostActivity
import io.github.yulbax.erkin.vpn.connections.MatchedRule
import io.github.yulbax.erkin.vpn.connections.RouteOrigin
import io.github.yulbax.erkin.vpn.connections.ServicePurpose

internal class RouteView(val channel: ConnectionType, val name: String, val unreachable: Boolean) {
    val full: String get() = if (unreachable) "$name · ${Tr(Text.apps_server_unreachable)}" else name
}

internal fun ConnectionRoute.view(choices: ServerChoices): RouteView {
    val server = server?.takeIf { channel == ConnectionType.VPN }?.let(choices::labelOf)
    return RouteView(channel, server?.let { serverName(it.name) } ?: Tr(channel.label), server?.unreachable == true)
}

internal fun hostAmount(blocked: Boolean, attempts: Int, down: Long): String =
    if (blocked) Tr.plural(Plural.connections_attempts, attempts, attempts) else "↓ ${formatBytes(down)}"

internal fun ConnectionApp.displayName(): String = knownName ?: Tr(Text.connections_unknown_app)

internal fun HostActivity.details(servers: ServerChoices, sharedRule: Boolean): String {
    val purpose = when (purpose) {
        null, ServicePurpose.CORE -> null
        ServicePurpose.REQUEST -> Tr(Text.connections_purpose_request)
    }
    val origin = when (origin) {
        RouteOrigin.APP_CHANNEL -> null
        RouteOrigin.RULE -> Tr(Text.connections_by_rule)
        RouteOrigin.APP_RULE -> Tr(Text.connections_by_app_rule)
    }.takeUnless { sharedRule }
    val route = route.view(servers).full.takeUnless { blocked }
    return listOfNotNull(purpose, route, origin).joinToString(" · ")
}

internal fun matchedRuleName(rule: MatchedRule?, ruleSets: Map<String, RuleListState>, catalogSets: List<CatalogRuleSet>): String? = when (rule) {
    null -> null
    is MatchedRule.Own -> ruleValueName(rule.rule.match, rule.rule.value, ruleSets[rule.rule.value], catalogSets)
    is MatchedRule.Subscription -> {
        val (type, value) = rule.rule.display
        Tr(Text.connections_subscription_rule_named, "$type $value")
    }
}

internal fun HostAction.label(): String = when (this) {
    is HostAction.AddRule -> when (val target = scope) {
        is RuleScope.Address -> Tr(Text.connections_rule_menu)
        is RuleScope.Site -> Tr(Text.connections_rule_site, target.value)
    }
    is HostAction.CopyAddress -> Tr(Text.connections_copy)
    is HostAction.CopySite -> Tr(Text.connections_copy_site)
}
