package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.cli.tui.formRow
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RoutingRule
import io.github.yulbax.erkin.ui.viewmodel.isBroken
import io.github.yulbax.erkin.ui.viewmodel.RuleForm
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
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleTarget

private val theme get() = Theme.current

internal sealed interface RulePicker {
    val row: String

    class Server(val pick: ServerPick) : RulePicker {
        override val row: String get() = RULE_SERVER_KEY
    }

    class App(val pick: AppPick) : RulePicker {
        override val row: String get() = RULE_APP_KEY
    }

    class Condition(val pick: ConditionPick, override val row: String) : RulePicker
}

internal class RuleEnvironment(val choices: ServerChoices, val apps: List<RuleAppChoice>, val appSearch: AppSearch, val ruleSets: Map<String, RuleListState>, val catalogSets: List<CatalogRuleSet>, val catalog: Catalog, val presets: PresetChoices, val geo: GeoChoices)

internal class RuleDraft(rule: RoutingRule?, val existing: Long?) {
    var form by mutableStateOf(rule?.let { RuleForm.of(it, isNew = existing == null) } ?: RuleForm())
        private set
    var picker: RulePicker? by mutableStateOf(null)
        private set
    private var returnRow: String? = null

    val isNew: Boolean get() = existing == null

    fun cycleTarget(by: Int) {
        val next = form.target?.let { TARGET_ORDER.indexOf(it) + by } ?: if (by > 0) 0 else -1
        form = form.withTarget(TARGET_ORDER[next.mod(TARGET_ORDER.size)])
    }

    fun open(next: RulePicker) {
        picker = next
    }

    fun closePicker() {
        returnRow = picker?.row
        picker = null
    }

    fun takeReturnRow(): String? = returnRow.also { returnRow = null }

    fun setServer(serverId: Long?) {
        form = form.copy(serverId = serverId)
    }

    fun setApp(app: String?) {
        form = form.copy(app = app)
    }

    fun setConditions(conditions: List<RuleCondition>, catalog: Catalog) {
        form = form.withConditions(conditions, catalog)
    }
}

internal fun TuiFrame.ruleDialog(
    draft: RuleDraft,
    env: RuleEnvironment,
    navigator: Navigator,
    onDismiss: () -> Unit,
    onSave: (RoutingRule) -> Unit
) {
    draft.picker?.let { return pickerDialog(it, draft, env, navigator) }
    draft.takeReturnRow()?.let { requestFocus(it) }
    val form = draft.form
    val rule = form.rule
    val save: () -> Unit = { if (rule != null) onSave(rule) }
    val title = if (draft.isNew) Text.new_rule else Text.edit_rule
    dialog("rule", Tr(title), onDismiss, confirm = Tr(Text.save) to save, dismiss = Tr(Text.cancel) to onDismiss, confirmEnabled = rule != null) {
        form.conditions.forEachIndexed { index, condition -> conditionRow(index, condition, draft, env, navigator) }
        formRow(RULE_ADD_KEY, conditionsLabel(form.conditions.size), onActivate = { draft.pickCondition(null, RULE_ADD_KEY, env) }) {
            text("${Glyph.ADD} ${Tr(Text.tui_key_add)}", Look.Foreground(theme.primary))
        }
        cycleField("rule.target", Tr(Text.tui_key_route), form.target?.let { "${Glyph.DOT} ${Tr(it.channel.label)}" }.orEmpty(), form.target?.channel?.color() ?: theme.onSurface, onStep = draft::cycleTarget)
        if (form.target == null) note(Tr(Text.rule_target_differs), Look.Foreground(theme.onSurfaceVariant))
        if (form.target == RuleTarget.VPN) serverRow(draft, env.choices)
        appRow(draft, env)
    }
}

private fun RuleDraft.pickCondition(editing: RuleCondition?, row: String, env: RuleEnvironment) {
    env.presets.ensure()
    open(RulePicker.Condition(ConditionPick(form.conditions, editing, env.catalog), row))
}

private fun conditionsLabel(index: Int): String = if (index == 0) Tr(Text.tui_conditions) else ""

private fun TuiFrame.conditionRow(index: Int, condition: RuleCondition, draft: RuleDraft, env: RuleEnvironment, navigator: Navigator) {
    val name = condition.name(env.ruleSets, env.catalog)
    val row = "rule.condition.$index"
    formRow(row, conditionsLabel(index), onActivate = {
        val options = listOf(
            ChoiceOption(Tr(Text.tui_key_change)) { draft.pickCondition(condition, row, env) },
            ChoiceOption(Tr(Text.tui_key_delete)) { draft.setConditions(draft.form.conditions - condition, env.catalog) }
        )
        navigator.ask(Ask.Choice(name, options))
    }) {
        if (condition.isBroken(env.ruleSets, env.catalog)) text("${Glyph.WARNING} ", Look.Foreground(theme.warning))
        text(name)
        text(" · ${condition.description(env.ruleSets, env.catalog)}", Look.Foreground(theme.onSurfaceVariant))
        filler()
        text(Glyph.CHEVRON, Look.Foreground(theme.onSurfaceVariant))
    }
}

private fun TuiFrame.serverRow(draft: RuleDraft, choices: ServerChoices) {
    val form = draft.form
    val server = choices.menuServer(ConnectionType.VPN, form.serverId) ?: return
    val open = { draft.open(RulePicker.Server(ServerPick.opening(choices, choices.current(ConnectionType.VPN, form.serverId)))) }
    pickField(RULE_SERVER_KEY, Tr(Text.apps_server_title), if (server.unreachable) "${Glyph.WARNING} ${server.name}" else server.name, open)
}

private fun TuiFrame.appRow(draft: RuleDraft, env: RuleEnvironment) {
    val form = draft.form
    val name = form.app?.let { id -> env.apps.firstOrNull { it.packageName == id }?.name ?: executableName(id) } ?: Tr(Text.rule_app_all)
    pickField(RULE_APP_KEY, Tr(Text.rule_app), name) { draft.open(RulePicker.App(AppPick.opening(env.apps, env.appSearch, form.app))) }
}

private fun TuiFrame.pickerDialog(picker: RulePicker, draft: RuleDraft, env: RuleEnvironment, navigator: Navigator) {
    val form = draft.form
    when (picker) {
        is RulePicker.Server -> {
            val current = env.choices.current(ConnectionType.VPN, form.serverId)
            val subtitle = form.rule?.title(env.ruleSets, env.catalog) ?: Tr(if (draft.isNew) Text.new_rule else Text.edit_rule)
            serverPickerDialog(picker.pick, env.choices, current, subtitle, draft::closePicker, draft::setServer)
        }
        is RulePicker.Condition -> conditionDialog(picker.pick, env, navigator, draft::closePicker) { draft.setConditions(it, env.catalog) }
        is RulePicker.App -> ruleAppDialog(picker.pick, env.apps, env.appSearch, form.app, draft::closePicker, draft::setApp)
    }
}

private const val RULE_ADD_KEY = "rule.add"
private const val RULE_SERVER_KEY = "rule.server"
private const val RULE_APP_KEY = "rule.app"
