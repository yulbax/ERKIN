package io.github.yulbax.erkin.cli.screens.connections

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.apps.color
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.rules.RuleDraft
import io.github.yulbax.erkin.cli.screens.rules.RuleEnvironment
import io.github.yulbax.erkin.cli.screens.rules.ruleDialog
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.ButtonKind
import io.github.yulbax.erkin.cli.tui.Clipboard
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.branchSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.button
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.NoteTone
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.inset
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.ui.viewmodel.ConnectionApp
import io.github.yulbax.erkin.ui.viewmodel.HostAction
import io.github.yulbax.erkin.ui.viewmodel.HostActions
import io.github.yulbax.erkin.ui.viewmodel.RuleReach
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.connections.AddressActivity
import io.github.yulbax.erkin.vpn.connections.HostActivity
import io.github.yulbax.erkin.vpn.core.RuleTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

private enum class AppTab { HOSTS, RULES }

private class HostLine(val host: HostActivity, val ruleNames: List<String?>) {
    val key: String = "${host.host}|${host.route}|${host.origin}|${host.purpose}"
    val many: Boolean = host.addresses.size > 1
    val sharedRule: String? = ruleNames.distinct().singleOrNull()
}

class ConnectionAppPage private constructor(
    private val models: TuiModels,
    private val navigator: Navigator,
    private val matches: (ConnectionApp) -> Boolean
) : Page {
    private var tab = AppTab.HOSTS
    private val expanded = mutableSetOf<String>()
    private var draft: RuleDraft? by mutableStateOf(null)
    private var focusPending: String? = null
    private var placed = false
    private var shownName: String? = null

    override val header: PageHeader
        get() {
            val app = models.connections.apps.value.firstOrNull(matches) ?: return PageHeader(shownName)
            val servers = models.connections.serverChoices.value
            shownName = app.displayName()
            return PageHeader(
                app.displayName(),
                notes = listOfNotNull(
                    HeaderNote(Tr(Text.connections_service_subtitle), NoteTone.MUTED).takeIf { app.isService },
                    app.route(servers)?.let { HeaderNote(Tr(Text.connections_channel, it.view(servers).full), NoteTone.MUTED) }
                )
            )
        }

    override val changes: Flow<Any?> = merge(
        models.connections.apps, models.connections.serverChoices, models.connections.ruleIndex, models.connections.rulesByApp,
        models.rules.listStates, models.rules.catalogSets, models.rules.catalog, models.rules.presets.load, models.rules.geo.inventory, models.rules.geo.states, models.rules.apps, models.rules.serverChoices, models.rules.appSearch.programs
    )

    override val keys: Keys get() = keysOf()

    override fun TuiFrame.content() {
        val app = models.connections.apps.value.firstOrNull(matches)
        if (app == null) {
            pageMessage(Tr(Text.connections_empty))
            return
        }
        val servers = models.connections.serverChoices.value
        val rules = models.connections.rulesByApp.value[app.ruleApp].orEmpty()
        if (app.ruleReach != RuleReach.THIS_APP) tab = AppTab.HOSTS
        trafficSummary(app.activity.traffic, app.activity.attempts)
        if (app.ruleReach == RuleReach.THIS_APP) tabs(app, rules.size)
        space(rows = 1)
        when {
            tab == AppTab.HOSTS -> hosts(app, servers)
            rules.isEmpty() -> pageMessage(Tr(Text.connections_no_rules))
            else -> table(RULES_KEY, RULE_COLUMNS, rules.map { ruleRow(it) }, Look.Flex)
        }
        focusPending?.let {
            requestFocus(it)
            focusPending = null
        }
        draft?.let { current ->
            val environment = RuleEnvironment(models.rules.serverChoices.value, models.rules.apps.value, models.rules.appSearch, models.rules.listStates.value, models.rules.catalogSets.value, models.rules.catalog.value, models.rules.presets, models.rules.geo)
            ruleDialog(current, environment, navigator, onDismiss = { draft = null }) { saved, raw ->
                draft = null
                models.rules.save(null, saved.match, raw, saved.target, saved.serverId, saved.app)
            }
        }
    }

    private fun TuiFrame.tabs(app: ConnectionApp, rules: Int) {
        space(rows = 1)
        inset {
            button(HOSTS_TAB_KEY, Tr(Text.connections_tab_hosts, app.activity.hosts.size), kindOf(AppTab.HOSTS)) { tab = AppTab.HOSTS }
            text(" ")
            button(RULES_TAB_KEY, Tr(Text.connections_tab_rules, rules), kindOf(AppTab.RULES)) { tab = AppTab.RULES }
            filler()
        }
    }

    private fun kindOf(target: AppTab) = if (tab == target) ButtonKind.FILLED else ButtonKind.TEXT

    private fun TuiFrame.hosts(app: ConnectionApp, servers: ServerChoices) {
        val index = models.connections.ruleIndex.value
        val ruleSets = models.rules.listStates.value
        val catalog = models.rules.catalog.value
        val lines = app.activity.hosts.map { host ->
            HostLine(host, host.addresses.map { address -> matchedRuleName(address.rule?.let { index.match(it, app.ruleApp) }, ruleSets, catalog) })
        }
        if (!placed && lines.isNotEmpty()) {
            placed = true
            focusPending = hostKey(lines.first())
        }
        val items = lines.flatMap { line ->
            val addresses = if (line.many && line.key in expanded) {
                line.host.addresses.mapIndexed { position, address ->
                    addressRow(app, line, address, line.ruleNames[position])
                }
            } else {
                emptyList()
            }
            listOf(hostRow(app, line, servers)) + addresses
        }
        table(HOSTS_KEY, HOST_COLUMNS, items, Look.Flex)
    }

    private fun hostRow(app: ConnectionApp, line: HostLine, servers: ServerChoices): TableItem.Row {
        val host = line.host
        val channel = host.route.channel
        val details = host.details(servers, line.sharedRule != null)
        val open = line.key in expanded
        val main = listOfNotNull(
            Span(ROUTE_EDGE, Look.Foreground(channel.color())),
            Span(" ${host.host}"),
            Span(
                "  ${if (open) Tr(Text.connections_collapse) else Tr.plural(Plural.connections_addresses, host.addresses.size, host.addresses.size)} ${if (open) Glyph.EXPANDED else Glyph.CHEVRON}",
                Look.Foreground(theme.primary)
            ).takeIf { line.many }
        )
        return TableItem.Row(
            hostKey(line),
            listOf(
                Cell(main),
                if (details.isNotEmpty()) Cell(details, Look.Foreground(theme.onSurfaceVariant)) else Cell.EMPTY,
                line.sharedRule?.let { ruleChip(it, channel) } ?: Cell.EMPTY,
                amountCell(hostAmount(host.blocked, host.attempts, host.down))
            ),
            keys = {
                keysOf(
                    onSelect = { menu(app, host, host.host, HostActions.of(host, rules = app.ruleReach.offersRules)) },
                    onUnfold = if (line.many) { open -> unfold(line, open) } else null
                )
            }
        )
    }

    private fun keysOf(onSelect: (() -> Unit)? = null, onUnfold: ((open: Boolean) -> Unit)? = null, onDelete: (() -> Unit)? = null) = Keys(
        Button(Key.ENTER, Text.tui_key_select, onSelect != null) { onSelect?.invoke() } over navigator.back,
        Button(Key.LEFT_RIGHT, Text.tui_key_expand, onUnfold != null) { step -> onUnfold?.invoke(step > 0) } over
            Button(Key.D, Text.tui_key_delete, onDelete != null) { onDelete?.invoke() },
        navigator.power
    )

    private fun addressRow(app: ConnectionApp, line: HostLine, address: AddressActivity, ruleName: String?): TableItem.Row = TableItem.Row(
        addressKey(line, address),
        listOf(
            Cell(listOf(Span(ADDRESS_INDENT)) + branchSpans() + Span(" ${address.name}")),
            Cell.EMPTY,
            ruleName?.takeIf { line.sharedRule == null }?.let { ruleChip(it, line.host.route.channel) } ?: Cell.EMPTY,
            amountCell(hostAmount(line.host.blocked, address.connections, address.down))
        ),
        keys = {
            keysOf(
                onSelect = { menu(app, line.host, address.name, HostActions.of(address, rules = app.ruleReach.offersRules)) },
                onUnfold = { open -> if (!open) collapse(line) }
            )
        }
    )

    private fun unfold(line: HostLine, open: Boolean) {
        if (open) expanded.add(line.key) else expanded.remove(line.key)
    }

    private fun collapse(line: HostLine) {
        expanded.remove(line.key)
        focusPending = hostKey(line)
    }

    private fun ruleChip(name: String, channel: ConnectionType) =
        Cell(" $name ", Look.Foreground(channel.color()), Look.Background(theme.surfaceContainerHighest))

    private fun amountCell(amount: String) = Cell(amount, Look.Foreground(theme.onSurfaceVariant))

    private fun menu(app: ConnectionApp, host: HostActivity, title: String, actions: List<HostAction>) {
        if (actions.isEmpty()) return
        navigator.ask(Ask.Choice(title, actions.map { action -> ChoiceOption(action.label()) { perform(app, host, action) } }))
    }

    private fun perform(app: ConnectionApp, host: HostActivity, action: HostAction) {
        when (action) {
            is HostAction.AddRule -> draft = RuleDraft.of(HostActions.ruleDraft(host, action.scope, app), isNew = true)
            is HostAction.CopyAddress -> copy(action.address)
            is HostAction.CopySite -> copy(action.site)
        }
    }

    private fun copy(value: String) {
        val message = if (Clipboard.write(value)) Text.connections_copied else Text.tui_copy_failed
        navigator.show(Snackbar(Tr(message)))
    }

    private fun ruleRow(rule: RoutingRuleEntity): TableItem.Row {
        val channel = RuleTarget.fromWire(rule.target)?.channel
        return TableItem.Row(
            ruleKey(rule),
            listOf(
                Cell(listOf(Span("${Glyph.DOT} ", Look.Foreground(channel?.color() ?: theme.onSurfaceVariant)), Span(rule.value))),
                channel?.let { Cell(Tr(it.label), Look.Foreground(theme.onSurfaceVariant)) } ?: Cell.EMPTY
            ),
            keys = { keysOf(onDelete = { delete(rule) }) }
        )
    }

    private fun delete(rule: RoutingRuleEntity) =
        navigator.ask(Ask.Confirm(Tr(Text.delete_rule_message, rule.value)) { models.connections.deleteRule(rule) })

    private fun hostKey(line: HostLine) = "host.${line.key}"

    private fun addressKey(line: HostLine, address: AddressActivity) = "address.${line.key}|${address.name}"

    private fun ruleKey(rule: RoutingRuleEntity) = "rule.${rule.id}"

    companion object {
        private const val HOSTS_KEY = "hosts"
        private const val RULES_KEY = "rules"
        private const val HOSTS_TAB_KEY = "tab.hosts"
        private const val RULES_TAB_KEY = "tab.rules"
        private const val AMOUNT_WIDTH = 14
        private const val ADDRESS_INDENT = "  "
        private const val ROUTE_EDGE = "▌"
        private val HOST_COLUMNS = listOf(
            Column(ColumnWidth.Rest),
            Column(),
            Column(),
            Column(ColumnWidth.Fixed(AMOUNT_WIDTH), Align.END)
        )
        private val RULE_COLUMNS = listOf(Column(ColumnWidth.Rest), Column(align = Align.END))

        fun ofId(models: TuiModels, navigator: Navigator, id: String) = ConnectionAppPage(models, navigator) { it.id == id }
    }
}
