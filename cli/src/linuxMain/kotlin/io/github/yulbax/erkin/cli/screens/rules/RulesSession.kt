package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.moved
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.apps.ServerPick
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleOrigin
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget

internal class RuleServerPick(val rule: RoutingRuleEntity, val pick: ServerPick)

internal class RulesView(
    val rules: List<RoutingRuleEntity>,
    val listStates: Map<String, RuleListState>,
    val catalogSets: List<CatalogRuleSet>,
    val catalog: Catalog,
    val presets: PresetChoices,
    val choices: ServerChoices,
    val apps: List<RuleAppChoice>,
    appSearch: AppSearch,
    geo: GeoChoices
) {
    val environment = RuleEnvironment(choices, apps, appSearch, listStates, catalogSets, catalog, presets, geo)

    fun stateOf(rule: RoutingRuleEntity): RuleListState? =
        rule.toRule()?.let(RuleLists::url)?.let { listStates[it] ?: RuleListState() }

    fun appNameOf(rule: RoutingRuleEntity): String? =
        rule.app?.let { id -> apps.firstOrNull { it.packageName == id }?.name ?: executableName(id) }

    fun failed(rule: RoutingRuleEntity): Boolean =
        stateOf(rule)?.failed == true || lacks(rule)

    private fun lacks(rule: RoutingRuleEntity): Boolean = RuleMatch.fromWire(rule.type)?.let { catalog.lacks(it, rule.value) } == true

    fun scopeOf(rule: RoutingRuleEntity): String =
        listOfNotNull(
            RuleMatch.fromWire(rule.type)?.let { match -> RuleOrigin.of(match, rule.value, catalog).text() },
            appNameOf(rule)
        )
            .joinToString(SCOPE_SEPARATOR)

    fun displayName(rule: RoutingRuleEntity): String =
        RuleMatch.fromWire(rule.type)?.let { ruleValueName(it, rule.value, stateOf(rule), catalog) } ?: rule.value

    private companion object {
        const val SCOPE_SEPARATOR = " · "
    }
}

internal class RulesSession(val models: TuiModels, val navigator: Navigator) {
    private val viewModel get() = models.rules
    var draft: RuleDraft? by mutableStateOf(null)
    var serverPick: RuleServerPick? by mutableStateOf(null)

    fun view() = RulesView(viewModel.rules.value, viewModel.listStates.value, viewModel.catalogSets.value, viewModel.catalog.value, viewModel.presets, viewModel.serverChoices.value, viewModel.apps.value, viewModel.appSearch, viewModel.geo)

    fun add() {
        draft = RuleDraft.empty()
    }

    fun edit(rule: RoutingRuleEntity) {
        draft = RuleDraft.of(rule)
    }

    fun save(saved: RuleDraft, raw: String) {
        draft = null
        viewModel.save(saved.existing, saved.match, raw, saved.target, saved.serverId, saved.app)
    }

    fun delete(view: RulesView, rule: RoutingRuleEntity) {
        navigator.ask(Ask.Confirm(Tr(Text.delete_rule_message, view.displayName(rule))) { viewModel.delete(listOf(rule)) })
    }

    fun canMove(rule: RoutingRuleEntity, by: Int): Boolean = order().moved(rule.id, by) != null

    fun move(rule: RoutingRuleEntity, by: Int) {
        order().moved(rule.id, by)?.let(viewModel::reorder)
    }

    private fun order(): List<Long> = viewModel.rules.value.map { it.id }

    fun chooseTarget(view: RulesView, rule: RoutingRuleEntity) {
        val current = RuleTarget.fromWire(rule.target)
        val options = buildList {
            TARGET_ORDER.forEach { target ->
                add(target to ChoiceOption(Tr(target.channel.label)) { viewModel.setTarget(rule, target) })
                if (target == RuleTarget.VPN && current == target && view.choices.canChoose) {
                    val server = view.choices.label(target.channel, rule.serverId)?.let { serverName(it.name) }
                    add(null to ChoiceOption(Tr(Text.apps_server_title), server) { chooseServer(view, rule) })
                }
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_target), options.map { it.second }, options.indexOfFirst { it.first != null && it.first == current }.takeIf { it >= 0 }))
    }

    private fun chooseServer(view: RulesView, rule: RoutingRuleEntity) {
        serverPick = RuleServerPick(rule, ServerPick.opening(view.choices, view.choices.current(ConnectionType.VPN, rule.serverId)))
    }

    fun pickServer(rule: RoutingRuleEntity, serverId: Long?) = viewModel.setServer(rule, serverId)

    fun openRuleSets() = navigator.open(RuleSetsPage(models, navigator))
}
