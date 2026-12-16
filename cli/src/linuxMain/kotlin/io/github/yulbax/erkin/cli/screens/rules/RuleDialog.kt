package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.apps.ServerPick
import io.github.yulbax.erkin.cli.screens.apps.color
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.apps.menuServer
import io.github.yulbax.erkin.cli.screens.apps.serverPickerDialog
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.cycleField
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.pickField
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget

private val theme get() = Theme.current

internal sealed interface RulePicker {
    class Server(val pick: ServerPick) : RulePicker

    class App(val pick: AppPick) : RulePicker
}

internal class RuleEnvironment(val choices: ServerChoices, val apps: List<RuleAppChoice>, val appSearch: AppSearch, val ruleSets: Map<String, RuleListState>, val catalogSets: List<CatalogRuleSet>)

internal class RuleDraft(
    match: RuleMatch,
    value: String,
    target: RuleTarget,
    serverId: Long?,
    app: String?,
    val existing: RoutingRuleEntity? = null
) {
    var match by mutableStateOf(match)
    var value by mutableStateOf(value)
    var target by mutableStateOf(target)
    var serverId by mutableStateOf(serverId)
    var app by mutableStateOf(app)
    var picker: RulePicker? by mutableStateOf(null)
    var focusPending: Boolean = true

    val isNew: Boolean get() = existing == null
    val normalized: String? get() = match.normalize(value)

    fun cycleMatch(by: Int) {
        val current = if (match == RuleMatch.CATALOG) RuleMatch.RULE_SET else match
        val next = CYCLE_MATCHES[(CYCLE_MATCHES.indexOf(current) + by).mod(CYCLE_MATCHES.size)]
        if (next != match && (next in CHOICE_MATCHES || match in CHOICE_MATCHES)) value = ""
        match = next
    }

    fun cycleTarget(by: Int) {
        target = TARGET_ORDER[(TARGET_ORDER.indexOf(target) + by).mod(TARGET_ORDER.size)]
        if (target != RuleTarget.VPN) serverId = null
    }

    companion object {
        fun empty() = RuleDraft(RuleMatch.DOMAIN_SUFFIX, "", RuleTarget.DIRECT, null, null)

        fun of(rule: RoutingRuleEntity, isNew: Boolean = false): RuleDraft {
            val match = RuleMatch.fromWire(rule.type) ?: RuleMatch.DOMAIN_SUFFIX
            return RuleDraft(match, match.display(rule.value), RuleTarget.fromWire(rule.target) ?: RuleTarget.DIRECT, rule.serverId, rule.app, rule.takeUnless { isNew })
        }
    }
}

internal fun TuiFrame.ruleDialog(
    draft: RuleDraft,
    env: RuleEnvironment,
    navigator: Navigator,
    onDismiss: () -> Unit,
    onSave: (RuleDraft, String) -> Unit
) {
    val normalized = draft.normalized
    val save: () -> Unit = { if (normalized != null) onSave(draft, normalized) }
    if (draft.focusPending) {
        draft.focusPending = false
        requestFocus(if (draft.match in SET_MATCHES) RULE_SET_KEY else RULE_VALUE_KEY)
    }
    val title = if (draft.isNew) Text.new_rule else Text.edit_rule
    dialog("rule", Tr(title), onDismiss, confirm = Tr(Text.save) to save, dismiss = Tr(Text.cancel) to onDismiss) {
        cycleField("rule.match", Tr(Text.rule_type), Tr(draft.match.shortLabel), onStep = draft::cycleMatch)
        if (draft.match in SET_MATCHES) ruleSetChoice(draft, env.ruleSets, env.catalogSets, navigator) else valueField(draft, normalized, save)
        cycleField("rule.target", Tr(Text.rule_target), "${Glyph.DOT} ${Tr(draft.target.channel.label)}", draft.target.channel.color(), draft::cycleTarget)
        if (draft.target == RuleTarget.VPN) serverRow(draft, env.choices)
        appRow(draft, env)
    }
    pickers(draft, env)
}

private fun TuiFrame.valueField(draft: RuleDraft, normalized: String?, save: () -> Unit) {
    textField(RULE_VALUE_KEY, draft.value, { draft.value = it.replace("\n", "") }, placeholder = Tr(draft.match.example), label = Tr(Text.rule_value), onSubmit = save)
    val invalid = draft.value.isNotBlank() && normalized == null
    when {
        invalid -> text("   ${Tr(Text.rule_invalid)}", Look.Foreground(theme.error))
        normalized != null && normalized != draft.value.trim() -> text("   ${Tr(Text.rule_saved_as, normalized)}", Look.Foreground(theme.onSurfaceVariant))
    }
}

private class SetOption(val match: RuleMatch, val value: String, val name: String)

private fun TuiFrame.ruleSetChoice(draft: RuleDraft, ruleSets: Map<String, RuleListState>, catalogSets: List<CatalogRuleSet>, navigator: Navigator) {
    if (ruleSets.isEmpty() && catalogSets.isEmpty()) {
        note(Tr(Text.rule_sets_none), Look.Foreground(theme.onSurfaceVariant))
        return
    }
    val library = (
        ruleSets.map { (url, state) -> SetOption(RuleMatch.RULE_SET, url, ruleSetName(url, state)) } +
            catalogSets.map { set -> SetOption(RuleMatch.CATALOG, set.id, set.name) }
        ).sortedBy { it.name.lowercase() }
    val chosen = library.indexOfFirst { it.match == draft.match && it.value == draft.value }
    val choose = {
        val options = library.map { option ->
            ChoiceOption(option.name) {
                draft.match = option.match
                draft.value = option.value
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_set_choose), options, chosen.takeIf { it >= 0 }))
    }
    pickField(RULE_SET_KEY, Tr(Text.rule_value), library.getOrNull(chosen)?.name ?: Tr(Text.rule_set_choose), choose)
}

private fun TuiFrame.serverRow(draft: RuleDraft, choices: ServerChoices) {
    val server = choices.menuServer(ConnectionType.VPN, draft.serverId) ?: return
    val open = { draft.picker = RulePicker.Server(ServerPick.opening(choices, choices.current(ConnectionType.VPN, draft.serverId))) }
    pickField("rule.server", Tr(Text.apps_server_title), if (server.unreachable) "${Glyph.WARNING} ${server.name}" else server.name, open)
}

private fun TuiFrame.appRow(draft: RuleDraft, env: RuleEnvironment) {
    val name = draft.app?.let { id -> env.apps.firstOrNull { it.packageName == id }?.name ?: executableName(id) } ?: Tr(Text.rule_app_all)
    pickField("rule.app", Tr(Text.rule_app), name) { draft.picker = RulePicker.App(AppPick.opening(env.apps, env.appSearch, draft.app)) }
}

private fun TuiFrame.pickers(draft: RuleDraft, env: RuleEnvironment) {
    val close = { draft.picker = null }
    when (val picker = draft.picker) {
        null -> Unit
        is RulePicker.Server -> {
            val current = env.choices.current(draft.target.channel, draft.serverId)
            val subtitle = draft.value.ifBlank { Tr(if (draft.isNew) Text.new_rule else Text.edit_rule) }
            serverPickerDialog(picker.pick, env.choices, current, subtitle, close) { draft.serverId = it }
        }
        is RulePicker.App -> ruleAppDialog(picker.pick, env.apps, env.appSearch, draft.app, close) { draft.app = it }
    }
}

private val CHOICE_MATCHES = setOf(RuleMatch.RULE_SET, RuleMatch.CATALOG, RuleMatch.COUNTRY)
private val SET_MATCHES = setOf(RuleMatch.RULE_SET, RuleMatch.CATALOG)
private val CYCLE_MATCHES = RuleMatch.entries.filter { it != RuleMatch.CATALOG }
private const val RULE_VALUE_KEY = "rule.value"
private const val RULE_SET_KEY = "rule.set"
