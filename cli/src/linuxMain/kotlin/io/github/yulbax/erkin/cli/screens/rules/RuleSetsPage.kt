package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.cli.screens.KeyHint
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.NAME_COLUMN_MAX
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

private enum class RuleSetsPageKey(val char: Char, val label: Text, val brief: Boolean, val act: RuleSetsSession.(RuleSetsView) -> Unit) {
    ADD('a', Text.add, true, { startAddLink() }),
    CATALOG('p', Text.tui_key_catalog, false, { view -> chooseCatalog(view) }),
    COUNTRY('g', Text.rule_sets_pick_country, false, { chooseCountry() });

    fun hint() = KeyHint(char.toString(), Tr(label), brief)

    companion object {
        fun of(char: Char?): RuleSetsPageKey? = entries.firstOrNull { it.char == char }
    }
}

private enum class RuleSetsRowKey(val char: Char, val label: Text, val brief: Boolean, val act: RuleSetsSession.(RuleSetsView, RuleSetEntry) -> Unit) {
    EDIT('e', Text.rename, false, { _, entry -> rename(entry) }),
    DELETE('d', Text.delete, true, { view, entry -> delete(view, entry) }),
    UPDATE('r', Text.rule_list_update, true, { _, entry -> update(entry) });

    fun hint() = KeyHint(char.toString(), Tr(label), brief)

    companion object {
        fun of(char: Char?): RuleSetsRowKey? = entries.firstOrNull { it.char == char }
    }
}

class RuleSetsPage(models: TuiModels, private val navigator: Navigator) : Page {
    private val session = RuleSetsSession(models, navigator)

    override val header: PageHeader get() = PageHeader("${Tr(Text.rule_sets_title)} · ${session.view().library.size}")

    override val changes: Flow<Any?> = models.ruleSets.let { merge(it.states, it.usage, it.catalog, it.catalogSets, it.catalogStates, it.catalogUsage, it.apps, it.geoStates, it.geo.inventory, it.presets.load, it.serverChoices, it.appSearch.programs) }

    override val hints: List<KeyHint>
        get() = listOf(KeyHint("Enter", Tr(Text.new_rule)), RuleSetsPageKey.ADD.hint()) +
            RuleSetsRowKey.entries.map { it.hint() } +
            RuleSetsPageKey.entries.filter { it != RuleSetsPageKey.ADD }.map { it.hint() }

    override fun TuiFrame.content() {
        val view = session.view()
        if (view.library.isEmpty()) pageMessage(Tr(Text.tui_rule_sets_empty, RuleSetsPageKey.CATALOG.char, RuleSetsPageKey.ADD.char))
        table(LIST_KEY, COLUMNS, view.library.map { ruleSetRow(view, it) } + geoItems(view), Look.Flex)
        overlays(view)
    }

    override fun onKey(input: TuiInput): Boolean {
        val key = RuleSetsPageKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session, session.view())
        return true
    }

    private fun ruleSetRow(view: RuleSetsView, entry: RuleSetEntry) = TableItem.Row(
        ruleSetKey(entry),
        listOf(Cell(entry.name), statusCell(entry)),
        onActivate = { session.open(entry) },
        onInput = { input -> rowInput(view, entry, input) }
    )

    private fun geoItems(view: RuleSetsView): List<TableItem> {
        if (view.geo.isEmpty()) return emptyList()
        return listOf<TableItem>(TableItem.Header(Tr(Text.geo_bases))) + view.geo.entries.sortedBy { it.key }.map { (base, state) -> geoRow(base, state) }
    }

    private fun geoRow(base: GeoBase, state: GeoBaseState) = TableItem.Row(
        "geo.${base.name}",
        listOf(Cell(Tr(base.label)), Cell(state.text(), Look.Foreground(state.textColor()))),
        onInput = { input ->
            val update = RuleSetsRowKey.of((input as? TuiInput.Typed)?.shortcut) == RuleSetsRowKey.UPDATE
            if (update) session.updateGeo(base, state)
            update
        },
        details = { Tr(Text.geo_bases_description) }
    )

    private fun rowInput(view: RuleSetsView, entry: RuleSetEntry, input: TuiInput): Boolean {
        val key = RuleSetsRowKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session, view, entry)
        return true
    }

    private fun TuiFrame.overlays(view: RuleSetsView) {
        session.addLink?.let { addLinkDialog(it) }
        session.draft?.let { draft ->
            ruleDialog(draft, view.environment, navigator, onDismiss = { session.draft = null }, onSave = session::save)
        }
    }

    private fun TuiFrame.addLinkDialog(form: AddLinkForm) {
        val close = { session.addLink = null }
        val submit = { session.submitLink(form) }
        dialog("addlink", Tr(Text.rule_sets_add_title), close, Tr(Text.rule_set_download) to { submit() }, Tr(Text.cancel) to close) {
            textField("addlink.link", form.link, { form.link = it.replace("\n", "") }, placeholder = Tr(Text.rule_set_link_example), label = Tr(Text.rule_set_link), onSubmit = { submit() })
            if (session.isInvalidLink(form)) text("   ${Tr(Text.rule_invalid)}", Look.Foreground(theme.error))
            textField("addlink.name", form.name, { form.name = it.replace("\n", "") }, placeholder = Tr(Text.rule_set_name_optional), label = Tr(Text.name_label), onSubmit = { submit() })
            note(Tr(Text.rule_sets_formats), Look.Foreground(theme.onSurfaceVariant))
        }
    }

    private fun statusCell(entry: RuleSetEntry): Cell = when (entry) {
        is RuleSetEntry.Link -> Cell(entry.state.text(), Look.Foreground(entry.state.textColor()))
        is RuleSetEntry.Shared -> Cell(entry.state.text(), Look.Foreground(theme.onSurfaceVariant))
    }

    private fun ruleSetKey(entry: RuleSetEntry) = when (entry) {
        is RuleSetEntry.Link -> "set.${entry.url}"
        is RuleSetEntry.Shared -> "catalog.${entry.set.id}"
    }

    private companion object {
        const val LIST_KEY = "rulesets"
        val COLUMNS = listOf(Column(ColumnWidth.Content(max = NAME_COLUMN_MAX)), Column(ColumnWidth.Rest))
    }
}
