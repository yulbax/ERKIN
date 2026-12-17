package io.github.yulbax.erkin.cli.screens.byedpi

import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Align
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.NoteTone
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.StrategyCard
import io.github.yulbax.erkin.vpn.core.ByeDpiReachability
import kotlinx.coroutines.flow.Flow

private val theme get() = Theme.current

class ByeDpiPage(private val models: TuiModels, private val navigator: Navigator) : Page {
    private val session = ByeDpiSession(models, navigator)

    override val header: PageHeader
        get() {
            val view = session.view()
            val testing = view.run?.let { HeaderNote("${Glyph.PING} ${Tr(Text.byedpi_testing, it.done, it.total)}", NoteTone.WARNING) }
            val count = view.ui.cards.size.takeIf { it > 0 }?.let { Tr(Text.tui_count_strategies, it) }
            return PageHeader(count, listOfNotNull(testing))
        }

    override val changes: Flow<Any?> = models.byeDpi.uiState

    override val keys: Keys get() = keysOf(session.view(), null)

    override fun TuiFrame.content() {
        val view = session.view()
        val cards = view.ui.cards
        if (cards.isEmpty()) pageMessage(Tr(Text.byedpi_empty))
        table(LIST_KEY, COLUMNS, cards.map { strategyRow(view, it) }, Look.Flex)
        byeDpiOverlays(session, view)
    }

    private fun strategyRow(view: ByeDpiView, card: StrategyCard): TableItem.Row {
        val testing = view.run?.active?.contains(card.args) == true
        val muted = Look.Foreground(theme.onSurfaceVariant)
        val text = if (card.name.isBlank()) listOf(Span(card.args)) else listOf(Span(card.name), Span("  ${card.args}", muted))
        return TableItem.Row(
            strategyKey(card),
            listOf(
                if (card.active) Cell("${Glyph.DOT} ", Look.Foreground(theme.primary)) else Cell.EMPTY,
                Cell(text),
                if (card.pinned) Cell(PINNED, Look.Foreground(theme.warning)) else Cell.EMPTY,
                if (testing) Cell(WAITING, muted) else scoreCellOf(card.current?.score ?: EMPTY_SCORE)
            ),
            keys = { keysOf(view, card) }
        )
    }

    private fun keysOf(view: ByeDpiView, card: StrategyCard?) = Keys(
        Button(Key.ENTER, Text.tui_key_select, card != null) { card?.let(session::apply) } over
            Button(Key.S, Text.tui_key_find) { session.openSearch(view) },
        Button(Key.A, Text.tui_key_add) { session.add() } over
            Button(Key.D, Text.tui_key_delete, card != null) { card?.let(session::delete) },
        Button(Key.E, Text.tui_key_edit, card != null) { card?.let(session::edit) } over
            Button(Key.W, Text.tui_key_sites) { session.openSiteLists() },
        Button(Key.T, if (view.running) Text.tui_key_stop else Text.tui_key_test_all) { session.toggleTest(view) } over
            Button(Key.R, Text.tui_key_check, card != null) { card?.let { session.testOne(view, it) } },
        Button(Key.G, Text.tui_key_pin, card != null) { card?.let(session::togglePin) } over
            Button(Key.X, Text.tui_key_info, card != null) { card?.let(session::openDetails) },
        navigator.power
    )

    private fun strategyKey(card: StrategyCard) = "byedpi.${card.id}"

    private companion object {
        const val LIST_KEY = "byedpi"
        const val LEAD_WIDTH = 2
        const val PINNED = "★"
        const val WAITING = "···"
        val COLUMNS = listOf(
            Column(ColumnWidth.Fixed(LEAD_WIDTH)),
            Column(ColumnWidth.Rest, gap = 0),
            Column(),
            Column(ColumnWidth.Fixed(SCORE_WIDTH), Align.END)
        )
        val EMPTY_SCORE = ByeDpiReachability(0, 0)
    }
}
