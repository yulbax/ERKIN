package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.cli.screens.moveColumn
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.apps.color
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.apps.serverPickerDialog
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

class RulesPage(private val models: TuiModels, private val navigator: Navigator) : Page {
    private val session = RulesSession(models, navigator)

    override val header: PageHeader
        get() = PageHeader(session.view().rules.size.takeIf { it > 0 }?.let { Tr(Text.tui_count_rules, it) })

    override val changes: Flow<Any?> = models.rules.let { merge(it.rules, it.listStates, it.catalogSets, it.catalog, it.presets.load, it.geo.inventory, it.geo.states, it.apps, it.serverChoices, it.appSearch.programs) }

    override val keys: Keys get() = keysOf(session.view(), null)

    override fun TuiFrame.content() {
        val view = session.view()
        if (view.rules.isEmpty()) pageMessage(Tr(Text.rules_empty))
        table(LIST_KEY, COLUMNS, view.rules.map { ruleRow(view, it) }, Look.Flex)
        overlays(view)
    }

    private fun ruleRow(view: RulesView, rule: RoutingRuleEntity): TableItem {
        val target = RuleTarget.fromWire(rule.target)
        val server = target?.let { view.choices.label(it.channel, rule.serverId) }
        val muted = Look.Foreground(theme.onSurfaceVariant)
        val scope = listOfNotNull(Span("${Glyph.WARNING} ", Look.Foreground(theme.warning)).takeIf { view.failed(rule) }, Span(view.scopeOf(rule), muted))
        val route = target?.let {
            listOfNotNull(Span(ARROW, muted), Span(Tr(it.channel.label), Look.Foreground(it.channel.color())), server?.let { label -> Span(" · ${serverName(label.name)}", muted) })
        }.orEmpty()
        return TableItem.Row(
            ruleKey(rule),
            listOf(Cell(view.displayName(rule)), Cell(scope), Cell(route)),
            keys = { keysOf(view, rule) }
        )
    }

    private fun keysOf(view: RulesView, rule: RoutingRuleEntity?) = Keys(
        Button(Key.ENTER, Text.tui_key_change, rule != null) { rule?.let(session::edit) } over
            Button(Key.R, Text.tui_key_route, rule != null) { rule?.let { session.chooseTarget(view, it) } },
        Button(Key.A, Text.tui_key_add) { session.add() } over
            Button(Key.D, Text.tui_key_delete, rule != null) { rule?.let { session.delete(view, it) } },
        moveColumn({ by -> rule != null && session.canMove(rule, by) }) { by -> rule?.let { session.move(it, by) } },
        Button(Key.S, Text.tui_key_sets) { session.openRuleSets() } over navigator.tabs,
        navigator.power
    )

    private fun TuiFrame.overlays(view: RulesView) {
        session.draft?.let { draft ->
            ruleDialog(draft, view.environment, navigator, onDismiss = { session.draft = null }, onSave = session::save)
        }
        session.serverPick?.let { open ->
            val rule = open.rule
            val current = view.choices.current(ConnectionType.VPN, rule.serverId)
            serverPickerDialog(open.pick, view.choices, current, view.displayName(rule), { session.serverPick = null }) { session.pickServer(rule, it) }
        }
    }

    private fun ruleKey(rule: RoutingRuleEntity) = "rule.${rule.id}"

    private companion object {
        const val LIST_KEY = "rules"
        const val ARROW = "→ "
        val COLUMNS = listOf(Column(ColumnWidth.Content(max = 36)), Column(ColumnWidth.Content(max = 32)), Column(ColumnWidth.Rest))
    }
}
