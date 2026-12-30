package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.PickerFilter
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.cycleField
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.dialogRowWidth
import io.github.yulbax.erkin.cli.tui.keyHints
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.pickField
import io.github.yulbax.erkin.cli.tui.pickerDialog
import io.github.yulbax.erkin.cli.tui.pickerInput
import io.github.yulbax.erkin.cli.tui.pickerListRows
import io.github.yulbax.erkin.cli.tui.selectionSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.cli.tui.toggleSpans
import io.github.yulbax.erkin.geodata.GeoAttribute
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.geodata.GeoCode
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.ConditionChoices
import io.github.yulbax.erkin.ui.viewmodel.ConditionKind
import io.github.yulbax.erkin.ui.viewmodel.ConditionPage
import io.github.yulbax.erkin.ui.viewmodel.ConditionRow
import io.github.yulbax.erkin.ui.viewmodel.Country
import io.github.yulbax.erkin.ui.viewmodel.MANUAL_MATCHES
import io.github.yulbax.erkin.ui.viewmodel.PresetsState
import io.github.yulbax.erkin.ui.viewmodel.replacing
import io.github.yulbax.erkin.ui.viewmodel.toggling
import io.github.yulbax.erkin.vpn.core.ConditionInput
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleValues

private val theme get() = Theme.current

internal class ConditionPick(val present: List<RuleCondition>, val editing: RuleCondition?, catalog: Catalog) {
    private val typing = editing?.takeIf { ConditionPage.of(it, catalog) == ConditionPage.Manual }
    private var marked: List<RuleCondition>? by mutableStateOf(null)
    private var focusPending = true
    var returnKey: String? = null
        private set
    var page: ConditionPage by mutableStateOf(editing?.let { ConditionPage.of(it, catalog) } ?: ConditionPage.Kinds)
        private set
    var query by mutableStateOf("")
    var match by mutableStateOf(typing?.match ?: MANUAL_MATCHES.first())
    var value by mutableStateOf(typing?.let { it.match.display(it.value) }.orEmpty())

    val marking: Boolean get() = marked != null
    val chosen: List<RuleCondition> get() = marked ?: editing?.let(::listOf) ?: present
    val typed: ConditionInput get() = ConditionInput.of(match, value)

    fun open(next: ConditionPage) = show(next, null)

    fun back(): Boolean {
        val parent = page.parent ?: return false
        show(parent, page.rowKey)
        return true
    }

    fun toggle(condition: RuleCondition) {
        marked = chosen.toggling(condition).takeIf { it != present }
    }

    fun mark(conditions: List<RuleCondition>) {
        marked = chosen.replacing(null, conditions)
    }

    fun picked(condition: RuleCondition): List<RuleCondition> =
        marked?.takeIf { it.isNotEmpty() } ?: (marked ?: present).replacing(editing, listOf(condition))

    fun cycleMatch(by: Int) {
        val current = if (match == RuleMatch.CATALOG) RuleMatch.RULE_SET else match
        val next = MANUAL_MATCHES[(MANUAL_MATCHES.indexOf(current) + by).mod(MANUAL_MATCHES.size)]
        if (RuleMatch.RULE_SET in setOf(current, next)) value = ""
        match = next
    }

    fun takeFocus(): Boolean = focusPending.also { focusPending = false }

    private fun show(next: ConditionPage, focus: String?) {
        page = next
        query = ""
        returnKey = focus
        focusPending = true
    }

    private val ConditionPage.rowKey: String?
        get() = when (this) {
            ConditionPage.Presets -> ConditionRow.Presets(PresetsState.AVAILABLE).key
            is ConditionPage.Attributes -> ConditionRow.Site(code, checked = false, found = false).key
            else -> ConditionKind.entries.firstOrNull { it.page == this }?.let { ConditionRow.Kind(it).key }
        }
}

internal fun TuiFrame.conditionDialog(
    pick: ConditionPick,
    env: RuleEnvironment,
    navigator: Navigator,
    onDismiss: () -> Unit,
    onChange: (List<RuleCondition>) -> Unit
) {
    val finish = { changed: List<RuleCondition> ->
        env.presets.fetchAdded(pick.present, changed)
        onDismiss()
        onChange(changed)
    }
    val back = { if (!pick.back()) onDismiss() }
    if (pick.page == ConditionPage.Manual) manualDialog(pick, env, navigator, back, finish)
    else conditionList(pick, env, back, finish)
}

private fun TuiFrame.conditionList(pick: ConditionPick, env: RuleEnvironment, onBack: () -> Unit, finish: (List<RuleCondition>) -> Unit) {
    val presets = env.presets
    val choices = ConditionChoices(pick.chosen.toSet(), env.catalog, presets.load.value, env.geo.inventory.value, COUNTRIES, presets.downloads.value)
    val rows = choices.rows(pick.page, pick.query)
    if (pick.takeFocus()) {
        val current = rows.firstOrNull { pick.editing != null && it is ConditionRow.Choice && it.checked }?.key
        (pick.returnKey ?: current)?.let { requestFocus(it) }
    }
    val filter = PickerFilter(pick.query) { pick.query = it }
    val kinds = pick.page == ConditionPage.Kinds && pick.query.isBlank()
    val done = (Tr(Text.done) to { finish(pick.chosen) }).takeIf { pick.marking }
    val name = pick.page.title()
    val title = if (pick.marking) "$name · ${Tr(Text.servers_selected, pick.chosen.size)}" else name
    pickerDialog(SCOPE, title, filter, Tr(if (pick.page == ConditionPage.Kinds) Text.rule_condition_search else Text.tui_filter_hint), onBack, DIALOG_WIDTH, confirm = done) {
        val items = rows.map { row -> conditionItem(row, pick, env, filter, finish) }
        table(LIST_KEY, if (kinds) KIND_COLUMNS else CONDITION_COLUMNS, items, Look.maxHeight(pickerListRows(otherRows = HINT_ROWS, withButtons = done != null)), width = dialogRowWidth(DIALOG_WIDTH))
        keyHints(
            listOfNotNull(
                (Key.SPACE to Text.tui_key_mark).takeIf { pick.editing == null && !kinds },
                Key.ENTER to if (pick.marking && !kinds) Text.tui_key_done else Text.tui_key_select,
                Key.ESCAPE to Text.tui_key_back
            )
        )
    }
}

private fun conditionItem(row: ConditionRow, pick: ConditionPick, env: RuleEnvironment, filter: PickerFilter, finish: (List<RuleCondition>) -> Unit): TableItem {
    fun item(name: String, note: String?, mark: Cell = Cell.EMPTY, tail: Cell = Cell.EMPTY, onInput: ((TuiInput) -> Boolean)? = null, onPick: () -> Unit) =
        TableItem.Row(row.key, listOf(mark, Cell(name), note?.let(::muted) ?: Cell.EMPTY, tail), onActivate = onPick, onInput = pickerInput(filter, onInput))
    fun choice(condition: RuleCondition, checked: Boolean, name: String, note: String?, opens: ConditionPage? = null) = item(
        name = name,
        note = note,
        mark = Cell(if (pick.editing == null) toggleSpans(checked) else selectionSpans(checked)),
        tail = if (opens == null) Cell.EMPTY else NEXT,
        onInput = { input -> (pick.editing == null && Key.SPACE.stepOf(input) != null).also { if (it) pick.toggle(condition) } },
        onPick = { if (opens == null) finish(pick.picked(condition)) else pick.open(opens) }
    )
    return when (row) {
        is ConditionRow.Presets -> item(Tr(Text.rule_presets), Tr(row.state.note), tail = NEXT.takeIf { row.state == PresetsState.AVAILABLE } ?: Cell.EMPTY) {
            when (row.state) {
                PresetsState.AVAILABLE -> pick.open(ConditionPage.Presets)
                PresetsState.FAILED -> env.presets.retry()
                PresetsState.LOADING, PresetsState.NONE -> Unit
            }
        }
        is ConditionRow.Kind -> item(Tr(row.kind.caption), Tr(row.kind.note), tail = NEXT) { pick.open(row.kind.page) }
        is ConditionRow.Group -> TableItem.Header(row.group.title())
        is ConditionRow.Preset -> choice(row.condition, row.checked, row.set.name, found(row.found, Text.rule_preset, presetFetchNote(row.set, row.download) ?: presetParts(row.set)))
        is ConditionRow.CountryCode -> choice(row.condition, row.checked, row.country.name, found(row.found, Text.rule_type_country_short))
        is ConditionRow.Network -> choice(row.condition, row.checked, row.code, found(row.found, Text.rule_type_geoip_short))
        is ConditionRow.Site -> {
            val attributes = row.code.attributes.joinToString(" ") { "${GeoCode.ATTRIBUTE}$it" }.ifEmpty { null }
            choice(row.condition, row.checked, row.code.name, found(row.found, Text.rule_type_geosite_short, attributes), attributes?.let { ConditionPage.Attributes(row.code) })
        }
        is ConditionRow.Attribute -> {
            val attribute = row.attribute
            choice(row.condition, row.checked, attribute?.let { "${GeoCode.ATTRIBUTE}$it" } ?: Tr(Text.geo_attribute_all), attribute?.let(GeoAttribute::fromWire)?.let { Tr(it.meaning) })
        }
        is ConditionRow.MissingBase -> {
            val state = env.geo.states.value[row.base] ?: GeoBaseState()
            item("${Tr(row.base.label)}: ${state.text()}", Tr(Text.rule_set_download).takeIf { !state.downloading }) { if (!state.downloading) env.geo.download(row.base) }
        }
    }
}

private fun found(found: Boolean, kind: Text, note: String? = null): String? = listOfNotNull(Tr(kind).takeIf { found }, note).joinToString(" · ").ifEmpty { null }

private fun muted(text: String) = Cell(text, Look.Foreground(theme.onSurfaceVariant))

private fun TuiFrame.manualDialog(pick: ConditionPick, env: RuleEnvironment, navigator: Navigator, onBack: () -> Unit, finish: (List<RuleCondition>) -> Unit) {
    val typed = pick.typed
    val ready = typed.conditions.isNotEmpty() && typed.invalid.isEmpty()
    val done = {
        when {
            !ready -> Unit
            pick.marking -> {
                pick.mark(typed.conditions)
                onBack()
            }
            else -> finish(pick.present.replacing(pick.editing, typed.conditions))
        }
    }
    val lists = pick.match == RuleMatch.RULE_SET || pick.match == RuleMatch.CATALOG
    if (pick.takeFocus()) requestFocus(if (lists) SET_KEY else VALUE_KEY)
    dialog(SCOPE, pick.page.title(), onBack, confirm = Tr(Text.done) to done, dismiss = Tr(Text.back) to onBack, confirmEnabled = ready) {
        cycleField(MATCH_KEY, Tr(Text.rule_type), Tr(pick.match.shortLabel), onStep = pick::cycleMatch)
        if (lists) ruleSetField(pick, env.ruleSets, env.catalogSets, navigator) else valueField(pick, done)
    }
}

private fun TuiFrame.valueField(pick: ConditionPick, onSubmit: () -> Unit) {
    textField(VALUE_KEY, pick.value, { pick.value = it.replace("\n", " ") }, placeholder = Tr(pick.match.example), label = Tr(Text.rule_value), onSubmit = onSubmit)
    val typed = pick.typed
    val single = typed.conditions.singleOrNull()?.value
    when {
        typed.invalid.isNotEmpty() -> note(Tr(Text.rule_values_invalid, typed.invalid.joinToString(", ")), Look.Foreground(theme.error))
        single != null && single != pick.value.trim() -> text("   ${Tr(Text.rule_saved_as, single)}", Look.Foreground(theme.onSurfaceVariant))
    }
}

private class SetOption(val match: RuleMatch, val value: String, val name: String)

private fun TuiFrame.ruleSetField(pick: ConditionPick, ruleSets: Map<String, RuleListState>, catalogSets: List<CatalogRuleSet>, navigator: Navigator) {
    if (ruleSets.isEmpty() && catalogSets.isEmpty()) {
        note(Tr(Text.rule_sets_none), Look.Foreground(theme.onSurfaceVariant))
        return
    }
    val library = (
        ruleSets.map { (url, state) -> SetOption(RuleMatch.RULE_SET, url, ruleSetName(url, state)) } +
            catalogSets.map { set -> SetOption(RuleMatch.CATALOG, set.id, set.name) }
        ).sortedBy { it.name.lowercase() }
    val chosen = library.indexOfFirst { it.match == pick.match && it.value == pick.value }
    val choose = {
        val options = library.map { option ->
            ChoiceOption(option.name) {
                pick.match = option.match
                pick.value = option.value
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_set_choose), options, chosen.takeIf { it >= 0 }))
    }
    pickField(SET_KEY, Tr(Text.rule_value), library.getOrNull(chosen)?.name ?: Tr(Text.rule_set_choose), choose)
}

private fun ConditionPage.title(): String = when (this) {
    ConditionPage.Kinds -> Tr(Text.rule_condition_add)
    ConditionPage.Presets -> Tr(Text.rule_presets)
    is ConditionPage.Attributes -> code.name
    ConditionPage.Sites -> Tr(ConditionKind.SITES.caption)
    ConditionPage.Countries -> Tr(ConditionKind.COUNTRIES.caption)
    ConditionPage.Networks -> Tr(ConditionKind.NETWORKS.caption)
    ConditionPage.Manual -> Tr(ConditionKind.MANUAL.caption)
}

private val ConditionKind.caption: Text
    get() = when (this) {
        ConditionKind.SITES -> Text.rule_geosite_hint
        ConditionKind.COUNTRIES -> Text.rule_geoip_hint
        ConditionKind.NETWORKS, ConditionKind.MANUAL -> title
    }

private val ConditionKind.note: Text
    get() = when (this) {
        ConditionKind.SITES, ConditionKind.COUNTRIES -> title
        ConditionKind.NETWORKS -> Text.geo_networks_hint
        ConditionKind.MANUAL -> Text.rule_manual_hint
    }

private val PresetsState.note: Text
    get() = when (this) {
        PresetsState.AVAILABLE -> Text.rule_presets_hint
        PresetsState.LOADING -> Text.rule_presets_loading
        PresetsState.FAILED -> Text.rule_presets_failed
        PresetsState.NONE -> Text.rule_presets_none
    }

private val GeoAttribute.meaning: Text
    get() = when (this) {
        GeoAttribute.ADS -> Text.geo_attribute_ads
        GeoAttribute.TELEMETRY -> Text.geo_attribute_telemetry
        GeoAttribute.CHINA -> Text.geo_attribute_cn
        GeoAttribute.OUTSIDE_CHINA -> Text.geo_attribute_not_cn
    }

private const val SCOPE = "condition"
private const val LIST_KEY = "condition.list"
private const val MATCH_KEY = "condition.match"
private const val VALUE_KEY = "condition.value"
private const val SET_KEY = "condition.set"
private const val DIALOG_WIDTH = 68
private const val HINT_ROWS = 1
private val COUNTRIES = RuleValues.Country.CODES.map { Country(it, it) }
private val NEXT get() = muted(Glyph.CHEVRON)
private val KIND_COLUMNS = listOf(Column(ColumnWidth.Fixed(0)), Column(ColumnWidth.Content(max = 24), gap = 0), Column(ColumnWidth.Rest), Column(ColumnWidth.Fixed(1)))
private val CONDITION_COLUMNS = listOf(Column(ColumnWidth.Fixed(3)), Column(ColumnWidth.Rest, gap = 1), Column(ColumnWidth.Content(max = 30)), Column(ColumnWidth.Content(max = 1)))
