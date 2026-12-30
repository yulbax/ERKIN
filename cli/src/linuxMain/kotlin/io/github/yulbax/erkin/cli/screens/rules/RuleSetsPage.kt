package io.github.yulbax.erkin.cli.screens.rules

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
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
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.cli.tui.PageHeader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge

private val theme get() = Theme.current

class RuleSetsPage(models: TuiModels, private val navigator: Navigator) : Page {
    private val session = RuleSetsSession(models, navigator)

    override val header: PageHeader get() = PageHeader("${Tr(Text.rule_sets_title)} · ${session.view().library.size}")

    override val changes: Flow<Any?> = models.ruleSets.let { merge(it.states, it.usage, it.catalog, it.catalogSets, it.catalogStates, it.catalogUsage, it.apps, it.geoStates, it.geo.inventory, it.presets.load, it.presets.downloads, it.serverChoices, it.appSearch.programs) }

    override val keys: Keys get() = keysOf()

    override fun TuiFrame.content() {
        val view = session.view()
        table(LIST_KEY, COLUMNS, view.library.map { ruleSetRow(view, it) } + geoItems(view), Look.Flex)
        overlays(view)
    }

    private fun ruleSetRow(view: RuleSetsView, entry: RuleSetEntry) = TableItem.Row(
        ruleSetKey(entry),
        listOf(Cell(entry.name), statusCell(view, entry)),
        keys = { keysOf({ session.open(entry) }, { session.update(entry) }, { session.rename(entry) }, { session.delete(view, entry) }) }
    )

    private fun geoItems(view: RuleSetsView): List<TableItem> =
        listOf<TableItem>(TableItem.Header(Tr(Text.geo_bases))) + GeoBase.listed(view.geo.keys).map { base -> geoRow(base, view.geo[base] ?: GeoBaseState()) }

    private fun geoRow(base: GeoBase, state: GeoBaseState) = TableItem.Row(
        "geo.${base.name}",
        listOf(Cell(Tr(base.label)), Cell(state.text(), Look.Foreground(state.textColor()))),
        keys = { keysOf(onRefresh = { session.updateGeo(base, state) }) }
    )

    private fun keysOf(onSelect: (() -> Unit)? = null, onRefresh: (() -> Unit)? = null, onRename: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) = Keys(
        Button(Key.ENTER, Text.tui_key_select, onSelect != null) { onSelect?.invoke() } over
            Button(Key.E, Text.tui_key_change, onRename != null) { onRename?.invoke() },
        Button(Key.A, Text.tui_key_add) { session.startAddLink() } over
            Button(Key.D, Text.tui_key_delete, onDelete != null) { onDelete?.invoke() },
        Button(Key.R, Text.tui_key_refresh, onRefresh != null) { onRefresh?.invoke() } over navigator.back,
        navigator.power
    )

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

    private fun statusCell(view: RuleSetsView, entry: RuleSetEntry): Cell = when (entry) {
        is RuleSetEntry.Link -> Cell(
            if (entry.state.failed) entry.state.text() else "${Tr(Text.rule_set_own_link)} · ${entry.state.text()}",
            Look.Foreground(entry.state.textColor())
        )
        is RuleSetEntry.Shared -> Cell(
            "${Tr(Text.rule_preset_from, view.catalog.group(entry.set.group)?.title() ?: entry.set.group)} · ${entry.state.text()}",
            Look.Foreground(theme.onSurfaceVariant)
        )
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
