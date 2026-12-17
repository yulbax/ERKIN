package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.apps.ServerPick
import io.github.yulbax.erkin.cli.screens.apps.color
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.apps.menuServer
import io.github.yulbax.erkin.cli.screens.apps.serverPickerDialog
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.cycleField
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.pickField
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.catalog.Catalog
import io.github.yulbax.erkin.catalog.CatalogRuleSet
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.executableName
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.geodata.GeoAttribute
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.GeoChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetChoices
import io.github.yulbax.erkin.ui.viewmodel.PresetLoad
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues

private val theme get() = Theme.current

internal sealed interface RulePicker {
    class Server(val pick: ServerPick) : RulePicker

    class App(val pick: AppPick) : RulePicker
}

internal class RuleEnvironment(val choices: ServerChoices, val apps: List<RuleAppChoice>, val appSearch: AppSearch, val ruleSets: Map<String, RuleListState>, val catalogSets: List<CatalogRuleSet>, val catalog: Catalog, val presets: PresetChoices, val geo: GeoChoices)

internal class RuleDraft(
    match: RuleMatch,
    value: String,
    target: RuleTarget,
    serverId: Long?,
    app: String?,
    val existing: RoutingRuleEntity? = null
) {
    var match by mutableStateOf(match)
    var value by mutableStateOf(value)
    var target by mutableStateOf(target)
    var serverId by mutableStateOf(serverId)
    var app by mutableStateOf(app)
    var picker: RulePicker? by mutableStateOf(null)
    var focusPending: Boolean = true

    val isNew: Boolean get() = existing == null
    val normalized: String? get() = match.normalize(value)

    fun kind(catalog: Catalog): RuleMatch =
        if (match == RuleMatch.CATALOG && value.isNotEmpty() && catalog.preset(match, value) == null) RuleMatch.RULE_SET else match

    fun cycleMatch(by: Int, catalog: Catalog) {
        val current = kind(catalog)
        val next = CYCLE_MATCHES[(CYCLE_MATCHES.indexOf(current) + by).mod(CYCLE_MATCHES.size)]
        if (next != current && (next in CHOICE_MATCHES || current in CHOICE_MATCHES)) value = ""
        match = next
    }

    fun cycleTarget(by: Int) {
        target = TARGET_ORDER[(TARGET_ORDER.indexOf(target) + by).mod(TARGET_ORDER.size)]
        if (target != RuleTarget.VPN) serverId = null
    }

    companion object {
        fun empty() = RuleDraft(RuleMatch.DOMAIN_SUFFIX, "", RuleTarget.DIRECT, null, null)

        fun of(rule: RoutingRuleEntity, isNew: Boolean = false): RuleDraft {
            val match = RuleMatch.fromWire(rule.type) ?: RuleMatch.DOMAIN_SUFFIX
            return RuleDraft(match, match.display(rule.value), RuleTarget.fromWire(rule.target) ?: RuleTarget.DIRECT, rule.serverId, rule.app, rule.takeUnless { isNew })
        }
    }
}

internal fun TuiFrame.ruleDialog(
    draft: RuleDraft,
    env: RuleEnvironment,
    navigator: Navigator,
    onDismiss: () -> Unit,
    onSave: (RuleDraft, String) -> Unit
) {
    val normalized = draft.normalized
    val save: () -> Unit = { if (normalized != null) onSave(draft, normalized) }
    val kind = draft.kind(env.catalog)
    if (draft.focusPending) {
        draft.focusPending = false
        requestFocus(
            when (kind) {
                RuleMatch.CATALOG -> RULE_PRESET_KEY
                RuleMatch.RULE_SET -> RULE_SET_KEY
                in GEO_MATCHES -> RULE_GEO_KEY
                else -> RULE_VALUE_KEY
            }
        )
    }
    val title = if (draft.isNew) Text.new_rule else Text.edit_rule
    dialog("rule", Tr(title), onDismiss, confirm = Tr(Text.save) to save, dismiss = Tr(Text.cancel) to onDismiss) {
        val kindLabel = if (kind == RuleMatch.CATALOG) Tr(Text.rule_preset) else Tr(kind.shortLabel)
        cycleField("rule.match", Tr(Text.rule_type), kindLabel, onStep = { draft.cycleMatch(it, env.catalog) })
        when (kind) {
            RuleMatch.CATALOG -> presetChoice(draft, env, navigator)
            RuleMatch.RULE_SET -> ruleSetChoice(draft, env.ruleSets, env.catalogSets, navigator)
            in GEO_MATCHES -> geoChoice(draft, env.geo, navigator)
            else -> valueField(draft, normalized, save)
        }
        cycleField("rule.target", Tr(Text.rule_target), "${Glyph.DOT} ${Tr(draft.target.channel.label)}", draft.target.channel.color(), draft::cycleTarget)
        if (draft.target == RuleTarget.VPN) serverRow(draft, env.choices)
        appRow(draft, env)
    }
    pickers(draft, env)
}

private fun TuiFrame.valueField(draft: RuleDraft, normalized: String?, save: () -> Unit) {
    textField(RULE_VALUE_KEY, draft.value, { draft.value = it.replace("\n", "") }, placeholder = Tr(draft.match.example), label = Tr(Text.rule_value), onSubmit = save)
    val invalid = draft.value.isNotBlank() && normalized == null
    when {
        invalid -> text("   ${Tr(Text.rule_invalid)}", Look.Foreground(theme.error))
        normalized != null && normalized != draft.value.trim() -> text("   ${Tr(Text.rule_saved_as, normalized)}", Look.Foreground(theme.onSurfaceVariant))
    }
}

private class SetOption(val match: RuleMatch, val value: String, val name: String)

private fun TuiFrame.ruleSetChoice(draft: RuleDraft, ruleSets: Map<String, RuleListState>, catalogSets: List<CatalogRuleSet>, navigator: Navigator) {
    if (ruleSets.isEmpty() && catalogSets.isEmpty()) {
        note(Tr(Text.rule_sets_none), Look.Foreground(theme.onSurfaceVariant))
        return
    }
    val library = (
        ruleSets.map { (url, state) -> SetOption(RuleMatch.RULE_SET, url, ruleSetName(url, state)) } +
            catalogSets.map { set -> SetOption(RuleMatch.CATALOG, set.id, set.name) }
        ).sortedBy { it.name.lowercase() }
    val chosen = library.indexOfFirst { it.match == draft.match && it.value == draft.value }
    val choose = {
        val options = library.map { option ->
            ChoiceOption(option.name) {
                draft.match = option.match
                draft.value = option.value
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_set_choose), options, chosen.takeIf { it >= 0 }))
    }
    pickField(RULE_SET_KEY, Tr(Text.rule_value), library.getOrNull(chosen)?.name ?: Tr(Text.rule_set_choose), choose)
}

private fun TuiFrame.presetChoice(draft: RuleDraft, env: RuleEnvironment, navigator: Navigator) {
    val presets = env.catalog.presetGroups.flatMap { (group, sets) -> sets.map { group to it } }
    if (presets.isEmpty()) {
        env.presets.ensure()
        when (env.presets.load.value) {
            PresetLoad.FAILED -> pickField(RULE_PRESET_KEY, Tr(Text.rule_preset), Tr(Text.rule_presets_failed)) { env.presets.retry() }
            PresetLoad.LOADED -> note(Tr(Text.rule_presets_none), Look.Foreground(theme.onSurfaceVariant))
            PresetLoad.IDLE, PresetLoad.LOADING -> note(Tr(Text.rule_presets_loading), Look.Foreground(theme.onSurfaceVariant))
        }
        return
    }
    val downloads = env.presets.downloads.value
    val chosen = presets.indexOfFirst { it.second.id == draft.value }
    val choose = {
        val options = presets.map { (group, set) ->
            ChoiceOption("${group.title()} · ${set.name}", presetFetchNote(set, downloads[set.id])) {
                env.presets.fetch(set)
                draft.match = RuleMatch.CATALOG
                draft.value = set.id
                if (draft.isNew) {
                    draft.target = set.target
                    if (set.target != RuleTarget.VPN) draft.serverId = null
                }
            }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_presets), options, chosen.takeIf { it >= 0 }))
    }
    val set = presets.getOrNull(chosen)?.second
    pickField(RULE_PRESET_KEY, Tr(Text.rule_preset), set?.name ?: Tr(Text.rule_search_presets), choose)
    if (set != null) note(presetFetchNote(set, downloads[set.id]) ?: presetParts(set), Look.Foreground(theme.onSurfaceVariant))
}

private class GeoOption(val code: String, val note: String? = null)

private fun TuiFrame.geoChoice(draft: RuleDraft, geo: GeoChoices, navigator: Navigator) {
    val inventory = geo.inventory.value
    val match = draft.match
    val options = when (match) {
        RuleMatch.GEOSITE -> inventory.sites?.flatMap { code ->
            listOf(GeoOption(code.name)) + code.attributes.map { attribute -> GeoOption(code.code(attribute), GeoAttribute.fromWire(attribute)?.let { Tr(it.meaning) }) }
        }
        RuleMatch.GEOIP -> inventory.networks?.map { GeoOption(it) }
        else -> RuleValues.Country.CODES.map { GeoOption(it) }
    }
    if (options == null) {
        val base = if (match == RuleMatch.GEOSITE) GeoBase.SITE else GeoBase.IP
        val state = geo.states.value[base] ?: GeoBaseState()
        if (state.downloading) note("${Tr(base.label)}: ${state.text()}", Look.Foreground(state.textColor()))
        else pickField(RULE_GEO_KEY, Tr(base.label), "${state.text()} · ${Tr(Text.rule_set_download)}") { geo.download(base) }
        return
    }
    val chosen = options.indexOfFirst { it.code == draft.value }
    val choose = {
        val choices = options.map { option -> ChoiceOption(option.code, option.note) { draft.value = option.code } }
        navigator.ask(Ask.Choice(Tr(match.shortLabel), choices, chosen.takeIf { it >= 0 }))
    }
    pickField(RULE_GEO_KEY, Tr(Text.rule_value), draft.value.ifEmpty { Tr(match.example) }, onPick = choose)
}

private val GeoAttribute.meaning: Text
    get() = when (this) {
        GeoAttribute.ADS -> Text.geo_attribute_ads
        GeoAttribute.TELEMETRY -> Text.geo_attribute_telemetry
        GeoAttribute.CHINA -> Text.geo_attribute_cn
        GeoAttribute.OUTSIDE_CHINA -> Text.geo_attribute_not_cn
    }

private fun TuiFrame.serverRow(draft: RuleDraft, choices: ServerChoices) {
    val server = choices.menuServer(ConnectionType.VPN, draft.serverId) ?: return
    val open = { draft.picker = RulePicker.Server(ServerPick.opening(choices, choices.current(ConnectionType.VPN, draft.serverId))) }
    pickField("rule.server", Tr(Text.apps_server_title), if (server.unreachable) "${Glyph.WARNING} ${server.name}" else server.name, open)
}

private fun TuiFrame.appRow(draft: RuleDraft, env: RuleEnvironment) {
    val name = draft.app?.let { id -> env.apps.firstOrNull { it.packageName == id }?.name ?: executableName(id) } ?: Tr(Text.rule_app_all)
    pickField("rule.app", Tr(Text.rule_app), name) { draft.picker = RulePicker.App(AppPick.opening(env.apps, env.appSearch, draft.app)) }
}

private fun TuiFrame.pickers(draft: RuleDraft, env: RuleEnvironment) {
    val close = { draft.picker = null }
    when (val picker = draft.picker) {
        null -> Unit
        is RulePicker.Server -> {
            val current = env.choices.current(draft.target.channel, draft.serverId)
            val subtitle = draft.value.ifBlank { Tr(if (draft.isNew) Text.new_rule else Text.edit_rule) }
            serverPickerDialog(picker.pick, env.choices, current, subtitle, close) { draft.serverId = it }
        }
        is RulePicker.App -> ruleAppDialog(picker.pick, env.apps, env.appSearch, draft.app, close) { draft.app = it }
    }
}

private val GEO_MATCHES = setOf(RuleMatch.COUNTRY, RuleMatch.GEOSITE, RuleMatch.GEOIP)
private val CHOICE_MATCHES = setOf(RuleMatch.RULE_SET, RuleMatch.CATALOG) + GEO_MATCHES
private val CYCLE_MATCHES = listOf(RuleMatch.CATALOG) + RuleMatch.entries.filter { it != RuleMatch.CATALOG }
private const val RULE_VALUE_KEY = "rule.value"
private const val RULE_SET_KEY = "rule.set"
private const val RULE_PRESET_KEY = "rule.preset"
private const val RULE_GEO_KEY = "rule.geo"
