package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.ui.viewmodel.isBroken
import io.github.yulbax.erkin.ui.viewmodel.ConditionText
import io.github.yulbax.erkin.ui.viewmodel.RuleSummary
import io.github.yulbax.erkin.vpn.core.RoutingRule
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
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleTarget

internal class RuleServerPick(val rule: SavedRule, val pick: ServerPick)

internal class RulesView(
    val rules: List<SavedRule>,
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

    fun appNameOf(rule: RoutingRule): String? =
        rule.app?.let { id -> apps.firstOrNull { it.packageName == id }?.name ?: executableName(id) }

    fun summaryOf(rule: RoutingRule): RuleSummary =
        RuleSummary.of(rule.conditions.map { ConditionText(it.name(listStates, catalog), it.description(listStates, catalog), it.isBroken(listStates, catalog)) })

    fun scopeOf(rule: RoutingRule): String = listOfNotNull(summaryOf(rule).subtitle, appNameOf(rule)).joinToString(SCOPE_SEPARATOR)

    fun displayName(rule: RoutingRule): String = summaryOf(rule).title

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
        draft = RuleDraft(null, existing = null)
    }

    fun edit(rule: SavedRule) {
        draft = RuleDraft(rule.rule, rule.id)
    }

    fun save(rule: RoutingRule) {
        val existing = draft?.existing
        draft = null
        viewModel.save(existing, rule)
    }

    fun delete(view: RulesView, rule: SavedRule) {
        navigator.ask(Ask.Confirm(Tr(Text.delete_rule_message, view.displayName(rule.rule))) { viewModel.delete(listOf(rule)) })
    }

    fun canMove(rule: SavedRule, by: Int): Boolean = order().moved(rule.id, by) != null

    fun move(rule: SavedRule, by: Int) {
        order().moved(rule.id, by)?.let(viewModel::reorder)
    }

    private fun order(): List<Long> = viewModel.rules.value.map { it.id }

    fun chooseTarget(view: RulesView, rule: SavedRule) {
        val current = rule.rule.target
        val options = buildList {
            TARGET_ORDER.forEach { target ->
                add(target to ChoiceOption(Tr(target.channel.label)) { viewModel.setTarget(rule, target) })
                if (target == RuleTarget.VPN && current == target && view.choices.canChoose) {
                    val server = view.choices.label(target.channel, rule.rule.serverId)?.let { serverName(it.name) }
                    add(null to ChoiceOption(Tr(Text.apps_server_title), server) { chooseServer(view, rule) })
                }
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_target), options.map { it.second }, options.indexOfFirst { it.first != null && it.first == current }.takeIf { it >= 0 }))
    }

    private fun chooseServer(view: RulesView, rule: SavedRule) {
        serverPick = RuleServerPick(rule, ServerPick.opening(view.choices, view.choices.current(ConnectionType.VPN, rule.rule.serverId)))
    }

    fun pickServer(rule: SavedRule, serverId: Long?) = viewModel.setServer(rule, serverId)

    fun openRuleSets() = navigator.open(RuleSetsPage(models, navigator))
}
