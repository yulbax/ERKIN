package io.github.yulbax.erkin.cli.screens.byedpi

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.NAME_COLUMN_MAX
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.fieldWidth
import io.github.yulbax.erkin.cli.tui.textArea
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.inset
import io.github.yulbax.erkin.data.byedpi.SiteList
import io.github.yulbax.erkin.data.byedpi.SiteListDraft
import kotlinx.coroutines.flow.Flow

private val theme get() = Theme.current

private const val DIALOG_WIDTH = 76
private const val SITES_ROWS = 8
private const val NAME_KEY = "sitelist.name"
private const val SITES_KEY = "sitelist.sites"

internal class SiteListsPage(models: TuiModels, private val navigator: Navigator) : Page {
    private val session = SiteListsSession(models, navigator)

    override val header: PageHeader get() = PageHeader("${Tr(Text.byedpi_site_lists)} · ${session.view().lists.size}")

    override val changes: Flow<Any?> = models.siteLists.lists

    override val keys: Keys get() = keysOf(session.view(), null)

    override fun TuiFrame.content() {
        val view = session.view()
        inset { paragraph(Tr(Text.byedpi_site_lists_hint), Look.Foreground(theme.onSurfaceVariant)) }
        table(LIST_KEY, COLUMNS, view.lists.map { listRow(view, it) }, Look.Flex)
        session.form?.let { formDialog(it) }
    }

    private fun listRow(view: SiteListsView, list: SiteList): TableItem.Row {
        val count = Tr.plural(Plural.byedpi_site_count, list.sites.size, list.sites.size)
        val muted = Look.Foreground(theme.onSurfaceVariant)
        val summary = listOfNotNull(Span(count, muted), Span(" · ${Tr(Text.byedpi_site_list_modified)}", muted).takeIf { list.resettable })
        return TableItem.Row(
            siteListKey(list),
            listOf(Cell(toggleSpans(list.active)), Cell(list.name), Cell(summary)),
            keys = { keysOf(view, list) }
        )
    }

    private fun keysOf(view: SiteListsView, list: SiteList?) = Keys(
        Button(Key.ENTER, Text.tui_key_change, list != null) { list?.let(session::edit) } over
            Button(Key.SPACE, Text.tui_key_mark, list != null) { list?.let { session.toggle(view, it) } },
        Button(Key.A, Text.tui_key_add) { session.add() } over
            Button(Key.D, Text.tui_key_delete, list != null) { list?.let { session.delete(view, it) } },
        Button(Key.R, Text.tui_key_reset, list?.resettable == true) { list?.let(session::reset) } over navigator.back,
        navigator.power
    )

    private fun TuiFrame.formDialog(form: SiteListForm) {
        val close = { session.form = null }
        val save = { session.save(form) }
        if (form.focusPending) {
            form.focusPending = false
            requestFocus(NAME_KEY)
        }
        val title = if (form.existing == null) Text.byedpi_site_list_add else Text.byedpi_site_list_edit
        dialog("sitelist", Tr(title), close, Tr(Text.save) to save, Tr(Text.cancel) to close, width = DIALOG_WIDTH) {
            textField(NAME_KEY, form.name, { form.name = it.replace("\n", "").take(SiteListDraft.MAX_NAME_LENGTH) }, label = Tr(Text.name_label))
            textArea(SITES_KEY, form.text, { form.text = it }, fieldWidth(DIALOG_WIDTH), SITES_ROWS, label = Tr(Text.byedpi_site_list_sites))
        }
    }

    private fun siteListKey(list: SiteList) = "sitelist.${list.id}"

    private companion object {
        const val LIST_KEY = "sitelists"
        val COLUMNS = listOf(Column(), Column(ColumnWidth.Content(max = NAME_COLUMN_MAX), gap = 1), Column(ColumnWidth.Rest))
    }
}
