package io.github.yulbax.erkin.cli.screens.byedpi

import io.github.yulbax.erkin.cli.screens.formatDateTime
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.cursorRow
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.dialogListRows
import io.github.yulbax.erkin.cli.tui.dialogRowWidth
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.progressBar
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.NetworkResult
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.SearchRow
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.StrategyCard
import io.github.yulbax.erkin.vpn.core.ByeDpiQuality
import io.github.yulbax.erkin.vpn.core.ByeDpiReachability

private val theme get() = Theme.current

private const val DIALOG_WIDTH = 76
private const val PROGRESS_WIDTH = 24
private const val CHECK = "✓"
private const val SEARCH_LIST_KEY = "search.results"
private const val SEARCH_FIELD_ROWS = 2
private const val CROSS = "✗"
private val SEARCH_COLUMNS = listOf(Column(ColumnWidth.Rest), Column(ColumnWidth.Fixed(SCORE_WIDTH), Align.END), Column(gap = 1))

internal fun TuiFrame.byeDpiOverlays(session: ByeDpiSession, view: ByeDpiView) {
    val close = { session.dialog = null }
    when (val current = session.dialog) {
        null -> Unit
        is ByeDpiDialog.Search -> searchDialog(session, view, current)
        is ByeDpiDialog.Details -> view.ui.cards.firstOrNull { it.id == current.id }?.let { detailsDialog(it, current, close) } ?: close()
        is ByeDpiDialog.Edit -> editDialog(session, current, close)
    }
}

private fun TuiFrame.editDialog(session: ByeDpiSession, edit: ByeDpiDialog.Edit, close: () -> Unit) {
    val save = { session.save(edit) }
    dialog("strategy", Tr(Text.byedpi_edit), close, Tr(Text.save) to save, Tr(Text.cancel) to close, width = DIALOG_WIDTH) {
        textField("strategy.name", edit.name, { edit.name = it.replace("\n", "") }, label = Tr(Text.name_label), onSubmit = save)
        textField("strategy.args", edit.args, { edit.args = it.replace("\n", " ") }, label = Tr(Text.byedpi_args_label), onSubmit = save)
    }
}

private fun TuiFrame.searchDialog(session: ByeDpiSession, view: ByeDpiView, search: ByeDpiDialog.Search) {
    val viewModel = session.viewModel
    val close = { session.closeSearch(search) }
    val start = { if (view.idle) session.startSearch(search) }
    val primary = if (view.searching) Tr(Text.byedpi_stop) to viewModel::stop else Tr(Text.byedpi_search_start) to start
    dialog("search", Tr(Text.byedpi_search), close, primary, Tr(Text.tui_close) to close, width = DIALOG_WIDTH) {
        textField("search.sni", search.sni, { search.sni = it.replace("\n", "") }, label = Tr(Text.byedpi_search_sni), onSubmit = start)
        textField(
            "search.path", search.path, { search.path = it.replace("\n", "") },
            placeholder = Tr(Text.byedpi_search_custom_hint), label = Tr(Text.from_file), onSubmit = start
        )
        val running = view.run?.takeIf { view.searching }
        val offersBest = view.ui.search.any { !it.saved && it.score.reachable > 0 }
        running?.let { run ->
            row {
                text("   ${Tr(Text.byedpi_testing, run.done, run.total)} ")
                progressBar(if (run.total > 0) run.done.toDouble() / run.total else 0.0, theme.primary, PROGRESS_WIDTH)
            }
        }
        if (offersBest) {
            cursorRow("search.best", onActivate = viewModel::addBestFromSearch) { text(Tr(Text.byedpi_add_best), Look.Foreground(theme.primary)) }
        }
        val results = view.ui.search
        val otherRows = SEARCH_FIELD_ROWS + listOf(running != null, offersBest).count { it }
        table(
            SEARCH_LIST_KEY, SEARCH_COLUMNS, results.map { searchRow(session, it) },
            Look.maxHeight(dialogListRows(otherRows, withButtons = true)), width = dialogRowWidth(DIALOG_WIDTH)
        )
    }
}

private fun searchRow(session: ByeDpiSession, entry: SearchRow) = TableItem.Row(
    searchRowKey(entry),
    listOf(
        Cell(entry.args),
        scoreCellOf(entry.score),
        if (entry.saved) Cell(CHECK, Look.Foreground(theme.onSurfaceVariant)) else Cell.EMPTY
    ),
    onActivate = { if (!entry.saved) session.viewModel.addFromSearch(entry.args) }
)

private fun searchRowKey(entry: SearchRow) = "search.row.${entry.args}"

internal fun scoreCellOf(score: ByeDpiReachability): Cell =
    if (score.total == 0) Cell.EMPTY else Cell(score.text(), Look.Foreground(score.quality.color()))

internal fun TuiFrame.scoreCell(score: ByeDpiReachability) {
    if (score.total == 0) {
        text(" ".repeat(SCORE_WIDTH))
        return
    }
    text(score.text().padStart(SCORE_WIDTH), Look.Foreground(score.quality.color()))
}

private fun TuiFrame.detailsDialog(card: StrategyCard, details: ByeDpiDialog.Details, close: () -> Unit) {
    dialog("details", card.name.ifBlank { Tr(Text.byedpi_details) }, close, dismiss = Tr(Text.ok) to close, width = DIALOG_WIDTH) {
        note(card.args)
        if (card.results.isEmpty()) text("   ${Tr(Text.byedpi_not_tested)}", Look.Foreground(theme.onSurfaceVariant))
        card.results.forEach { networkSummary(it, details) }
    }
}

private fun TuiFrame.networkSummary(result: NetworkResult, details: ByeDpiDialog.Details) {
    val wire = result.network.wire
    val open = wire in details.expanded
    cursorRow("details.network.$wire", onActivate = { if (!details.expanded.remove(wire)) details.expanded.add(wire) }) {
        text(if (open) Glyph.EXPANDED else Glyph.FOLDER, Look.Foreground(theme.primary))
        text(" ${result.network.label()}", Look.Flex)
        text("${formatDateTime(result.testedAt)} ", Look.Foreground(theme.onSurfaceVariant))
        scoreCell(result.score)
    }
    if (result.groups.size > 1) {
        result.groups.forEach { score ->
            text("     ${Glyph.DOT} ${score.group} ${score.reachability.text()}", Look.Foreground(score.reachability.quality.color()))
        }
    }
    if (open) {
        result.sites.sortedBy { it.host }.forEach { site ->
            row {
                text("     ")
                text(if (site.reachable) CHECK else CROSS, Look.Foreground(if (site.reachable) ByeDpiQuality.GOOD.color() else theme.error))
                text(" ${site.host}")
            }
        }
    }
}
