package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.BranchMark
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.PickerFilter
import io.github.yulbax.erkin.cli.tui.Span
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.TuiKey
import io.github.yulbax.erkin.cli.tui.branchSpans
import io.github.yulbax.erkin.cli.tui.dialogRowWidth
import io.github.yulbax.erkin.cli.tui.pickerDialog
import io.github.yulbax.erkin.cli.tui.pickerInput
import io.github.yulbax.erkin.cli.tui.pickerListRows
import io.github.yulbax.erkin.cli.tui.selectionSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.screens.otherProgramsTitle
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.matchingAppQuery
import io.github.yulbax.erkin.ui.viewmodel.programChoices

private val theme get() = Theme.current

internal class AppPick(systemOpened: Boolean) {
    var systemOpened by mutableStateOf(systemOpened)
    private var focusPending = true

    fun takeFocusKey(current: String?): String? {
        if (!focusPending) return null
        focusPending = false
        return current?.let(::appKey) ?: ALL_KEY
    }

    companion object {
        fun opening(apps: List<RuleAppChoice>, appSearch: AppSearch, current: String?): AppPick {
            appSearch.search("")
            return AppPick(apps.any { !it.regular && it.packageName == current })
        }
    }
}

internal fun TuiFrame.ruleAppDialog(
    pick: AppPick,
    apps: List<RuleAppChoice>,
    appSearch: AppSearch,
    current: String?,
    onDismiss: () -> Unit,
    onChoose: (String?) -> Unit
) {
    pick.takeFocusKey(current)?.let { requestFocus(it) }
    val choose = { id: String? ->
        onDismiss()
        onChoose(id)
    }
    val query = appSearch.query
    val filter = PickerFilter(query, appSearch::search)
    val (regular, system) = apps.matchingAppQuery(query, RuleAppChoice::name, RuleAppChoice::packageName).partition { it.regular }
    pickerDialog("ruleapp", Tr(Text.rule_app), filter, Tr(Text.tui_filter_hint), onDismiss, DIALOG_WIDTH) {
        val all = if (query.isBlank()) listOf(pickRow(ALL_KEY, filter, current == null, listOf(Span(Tr(Text.rule_app_all))), onPick = { choose(null) })) else emptyList()
        val regularItems = regular.map { app -> appRow(app, filter, current, choose) }
        val systemItems = if (system.isEmpty()) emptyList() else {
            val shown = pick.systemOpened || query.isNotBlank()
            val folder = pickRow(
                SYSTEM_KEY,
                filter,
                selected = false,
                name = listOf(
                    Span("${if (shown) Glyph.EXPANDED else Glyph.FOLDER} ", Look.Foreground(theme.onSurfaceVariant)),
                    Span("${Tr(Text.rule_app_system)} · ${system.size}", Look.Bold)
                ),
                onPick = { pick.systemOpened = !shown },
                onInput = { input ->
                    when ((input as? TuiInput.Key)?.key) {
                        TuiKey.RIGHT -> true.also { pick.systemOpened = true }
                        TuiKey.LEFT -> true.also { pick.systemOpened = false }
                        else -> false
                    }
                }
            )
            val currentAt = system.indexOfFirst { it.packageName == current }
            val members = system.mapIndexed { index, app ->
                appRow(app, filter, current, choose, BranchMark.of(index, currentAt))
            }
            listOf(folder) + if (shown) members else emptyList()
        }
        val programs = programChoices(appSearch.programs.value).takeIf { query.isNotBlank() }.orEmpty()
        val programItems = if (programs.isEmpty()) emptyList() else listOf(TableItem.Header(otherProgramsTitle())) + programs.map { app -> appRow(app, filter, current, choose) }
        table(LIST_KEY, COLUMNS, all + regularItems + systemItems + programItems, Look.maxHeight(pickerListRows()), width = dialogRowWidth(DIALOG_WIDTH))
    }
}

private fun pickRow(
    key: String,
    filter: PickerFilter,
    selected: Boolean,
    name: List<Span>,
    note: Cell = Cell.EMPTY,
    onPick: () -> Unit,
    onInput: ((TuiInput) -> Boolean)? = null
) = TableItem.Row(key, listOf(Cell(selectionSpans(selected)), Cell(name), note), onActivate = onPick, onInput = pickerInput(filter, onInput))

private fun appRow(app: RuleAppChoice, filter: PickerFilter, current: String?, choose: (String?) -> Unit, branch: BranchMark? = null): TableItem.Row {
    val selected = current == app.packageName
    val note = if (app.bypassed) Tr(Text.rule_app_bypass_hint) else app.path
    return pickRow(
        appKey(app.packageName),
        filter,
        selected && branch == null,
        branch?.let(::branchSpans).orEmpty() + Span(app.name, Look.Foreground(if (selected) theme.primary else theme.onSurface)),
        note?.let { Cell(it, Look.Foreground(theme.onSurfaceVariant)) } ?: Cell.EMPTY,
        onPick = { choose(app.packageName) }
    )
}

private fun appKey(packageName: String) = "ruleapp.app.$packageName"

private const val ALL_KEY = "ruleapp.all"
private const val SYSTEM_KEY = "ruleapp.system"
private const val LIST_KEY = "ruleapp.list"
private const val DIALOG_WIDTH = 64
private const val NOTE_WIDTH = 24
private val COLUMNS = listOf(Column(ColumnWidth.Fixed(2)), Column(ColumnWidth.Rest, gap = 0), Column(ColumnWidth.Content(max = NOTE_WIDTH)))
