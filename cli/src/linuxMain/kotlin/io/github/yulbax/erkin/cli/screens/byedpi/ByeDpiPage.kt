package io.github.yulbax.erkin.cli.screens.byedpi

import io.github.yulbax.erkin.cli.screens.KeyHint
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
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.NoteTone
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.pageMessage
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel.StrategyCard
import io.github.yulbax.erkin.vpn.core.ByeDpiReachability
import kotlinx.coroutines.flow.Flow

private val theme get() = Theme.current

private enum class StrategyPageKey(val char: Char, val label: (ByeDpiView) -> Text, val brief: Boolean, val act: ByeDpiSession.(ByeDpiView) -> Unit) {
    TEST('t', { if (it.running) Text.byedpi_stop else Text.byedpi_test_all }, true, ByeDpiSession::toggleTest),
    SEARCH('f', { Text.tui_key_search }, true, ByeDpiSession::openSearch),
    ADD('a', { Text.add }, true, { add() }),
    SITE_LISTS('L', { Text.byedpi_site_lists }, true, { openSiteLists() });

    fun hint(view: ByeDpiView) = KeyHint(char.toString(), Tr(label(view)), brief)

    companion object {
        fun of(char: Char?): StrategyPageKey? = entries.firstOrNull { it.char == char }
    }
}

private enum class StrategyRowKey(val char: Char, val label: Text, val brief: Boolean, val act: ByeDpiSession.(ByeDpiView, StrategyCard) -> Unit) {
    TEST_ONE('T', Text.byedpi_test, true, { view, card -> testOne(view, card) }),
    EDIT('e', Text.edit, false, { _, card -> edit(card) }),
    RENAME('r', Text.rename, false, { _, card -> rename(card) }),
    PIN('p', Text.byedpi_pin, false, { _, card -> togglePin(card) }),
    DETAILS('i', Text.byedpi_details, false, { _, card -> openDetails(card) }),
    DELETE('d', Text.delete, false, { _, card -> delete(card) });

    fun hint() = KeyHint(char.toString(), Tr(label), brief)

    companion object {
        fun of(char: Char?): StrategyRowKey? = entries.firstOrNull { it.char == char }
    }
}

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

    override val hints: List<KeyHint>
        get() {
            val view = session.view()
            return listOf(KeyHint("Enter", Tr(Text.byedpi_apply)), StrategyPageKey.TEST.hint(view), StrategyRowKey.TEST_ONE.hint()) +
                StrategyPageKey.entries.filter { it != StrategyPageKey.TEST }.map { it.hint(view) } +
                StrategyRowKey.entries.filter { it != StrategyRowKey.TEST_ONE }.map { it.hint() }
        }

    override fun TuiFrame.content() {
        val view = session.view()
        val cards = view.ui.cards
        if (cards.isEmpty()) pageMessage(Tr(Text.byedpi_empty))
        table(LIST_KEY, COLUMNS, cards.map { strategyRow(view, it) }, Look.Flex)
        byeDpiOverlays(session, view)
    }

    override fun onKey(input: TuiInput): Boolean {
        val key = StrategyPageKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session, session.view())
        return true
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
            onActivate = { session.apply(card) },
            onInput = { input -> rowInput(view, card, input) }
        )
    }

    private fun rowInput(view: ByeDpiView, card: StrategyCard, input: TuiInput): Boolean {
        val key = StrategyRowKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session, view, card)
        return true
    }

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
