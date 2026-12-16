package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.screens.KeyHint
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
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

private enum class RulesPageKey(val char: Char, val label: Text, val brief: Boolean, val act: RulesSession.() -> Unit) {
    ADD('a', Text.add, true, RulesSession::add),
    RULE_SETS('R', Text.rule_sets_title, true, RulesSession::openRuleSets);

    fun hint() = KeyHint(char.toString(), Tr(label), brief)

    companion object {
        fun of(char: Char?): RulesPageKey? = entries.firstOrNull { it.char == char }
    }
}

private enum class RulesRowKey(val char: Char, val label: Text, val brief: Boolean, val act: RulesSession.(RulesView, RoutingRuleEntity) -> Unit) {
    EDIT('e', Text.edit, true, { _, rule -> edit(rule) }),
    DELETE('d', Text.delete, true, { view, rule -> delete(view, rule) }),
    UP('K', Text.tui_key_move, true, { _, rule -> move(rule, -1) }),
    DOWN('J', Text.tui_key_move, false, { _, rule -> move(rule, 1) }),
    TARGET('t', Text.rule_target, false, { _, rule -> chooseTarget(rule) }),
    SERVER('s', Text.apps_server_title, false, { view, rule -> chooseServer(view, rule) });

    companion object {
        fun of(char: Char?): RulesRowKey? = entries.firstOrNull { it.char == char }
    }
}

class RulesPage(private val models: TuiModels, private val navigator: Navigator) : Page {
    private val session = RulesSession(models, navigator)

    override val header: PageHeader
        get() = PageHeader(session.view().rules.size.takeIf { it > 0 }?.let { Tr(Text.tui_count_rules, it) })

    override val changes: Flow<Any?> = models.rules.let { merge(it.rules, it.listStates, it.catalogSets, it.catalog, it.presets.load, it.geo.inventory, it.geo.states, it.apps, it.serverChoices, it.appSearch.programs) }

    override val hints: List<KeyHint>
        get() = listOf(KeyHint("Enter", Tr(Text.edit), brief = false), RulesPageKey.ADD.hint()) +
            RulesRowKey.entries.filter { it != RulesRowKey.DOWN }.map { KeyHint(if (it == RulesRowKey.UP) "K/J" else it.char.toString(), Tr(it.label), it.brief) } +
            RulesPageKey.RULE_SETS.hint()

    override fun TuiFrame.content() {
        val view = session.view()
        if (view.rules.isEmpty()) pageMessage(Tr(Text.rules_empty))
        table(LIST_KEY, COLUMNS, view.rules.map { ruleRow(view, it) }, Look.Flex)
        overlays(view)
    }

    override fun onKey(input: TuiInput): Boolean {
        val key = RulesPageKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session)
        return true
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
            onActivate = { session.edit(rule) },
            onInput = { input -> rowInput(view, rule, input) }
        )
    }

    private fun rowInput(view: RulesView, rule: RoutingRuleEntity, input: TuiInput): Boolean {
        val key = RulesRowKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session, view, rule)
        return true
    }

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
