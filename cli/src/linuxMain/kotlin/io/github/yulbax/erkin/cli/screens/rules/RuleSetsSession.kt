package io.github.yulbax.erkin.cli.screens.rules

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.ChoiceOption
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Glyph
import io.github.yulbax.erkin.data.rules.RoutingRuleEntity
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoBaseState
import io.github.yulbax.erkin.rulelist.RuleListError
import io.github.yulbax.erkin.rulelist.RuleListException
import io.github.yulbax.erkin.rulelist.RuleListState
import io.github.yulbax.erkin.ui.viewmodel.RuleAppChoice
import io.github.yulbax.erkin.ui.viewmodel.AppSearch
import io.github.yulbax.erkin.ui.viewmodel.RuleSetPreset
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.vpn.core.RuleListSource
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleValues

internal class AddLinkForm {
    var link: String = ""
    var name: String = ""
}

internal class RuleSetEntry(val url: String, val name: String, val state: RuleListState)

internal class RuleSetsView(
    val states: Map<String, RuleListState>,
    val usage: Map<String, List<RoutingRuleEntity>>,
    val choices: ServerChoices,
    val apps: List<RuleAppChoice>,
    val geo: Map<GeoBase, GeoBaseState>,
    appSearch: AppSearch
) {
    val library: List<RuleSetEntry> =
        states.map { (url, state) -> RuleSetEntry(url, ruleSetName(url, state), state) }.sortedBy { it.name.lowercase() }

    val environment = RuleEnvironment(choices, apps, appSearch, states)
}

internal class RuleSetsSession(models: TuiModels, val navigator: Navigator) {
    private val viewModel = models.ruleSets
    var addLink: AddLinkForm? by mutableStateOf(null)
    var draft: RuleDraft? by mutableStateOf(null)

    fun view() = RuleSetsView(viewModel.states.value, viewModel.usage.value, viewModel.serverChoices.value, viewModel.apps.value, viewModel.geoStates.value, viewModel.appSearch)

    fun startAddLink() {
        addLink = AddLinkForm()
    }

    fun submitLink(form: AddLinkForm): Boolean {
        val url = viewModel.normalizeLink(form.link) ?: return false
        addLink = null
        viewModel.add(RuleListSource(url, null), form.name) { failure ->
            report(failure)
            if (failure == null) draft = RuleDraft(RuleMatch.RULE_SET, url, RuleTarget.DIRECT, null, null)
        }
        return true
    }

    fun isInvalidLink(form: AddLinkForm): Boolean = form.link.isNotBlank() && viewModel.normalizeLink(form.link) == null

    fun chooseCatalog(view: RuleSetsView) {
        val options = RuleSetPreset.entries.map { preset ->
            val installed = view.states[preset.url]?.installed != null
            val note = listOfNotNull(Tr(preset.group.label), "${Glyph.TOGGLE_OPEN}${Glyph.TOGGLE_ON}${Glyph.TOGGLE_CLOSE}".takeIf { installed }).joinToString(" ")
            ChoiceOption(Tr(preset.label), note) { if (!installed) downloadPreset(preset) }
        }
        navigator.ask(Ask.Choice(Tr(Text.rule_sets_title), options))
    }

    fun chooseCountry() {
        navigator.ask(Ask.Input(Tr(Text.rule_country)) { raw ->
            val code = RuleValues.Country.normalize(raw)
            if (code == null) navigator.show(Snackbar(Tr(Text.rule_invalid))) else draft = RuleDraft(RuleMatch.COUNTRY, code, RuleTarget.DIRECT, null, null)
        })
    }

    fun rename(entry: RuleSetEntry) {
        navigator.ask(Ask.Input(Tr(Text.tui_name_prompt), entry.state.name.orEmpty()) { viewModel.rename(entry.url, it) })
    }

    fun delete(view: RuleSetsView, entry: RuleSetEntry) {
        val message = Tr(Text.rule_set_delete_message, entry.name)
        val using = view.usage[entry.url].orEmpty()
        val question = if (using.isNotEmpty()) "$message ${Tr(Text.rule_set_delete_rules, using.size)}" else message
        navigator.ask(Ask.Confirm(question) { viewModel.delete(entry.url, using) })
    }

    fun update(entry: RuleSetEntry) {
        if (!entry.state.downloading) viewModel.update(entry.url, ::report)
    }

    fun updateGeo(base: GeoBase, state: GeoBaseState) {
        if (!state.downloading) viewModel.updateGeo(base, ::report)
    }

    fun save(saved: RuleDraft, raw: String) {
        draft = null
        val companions = saved.companions.takeIf { saved.match == RuleMatch.RULE_SET }.orEmpty()
        viewModel.createRule(saved.match, raw, saved.target, saved.serverId, saved.app, companions)
    }

    private fun downloadPreset(preset: RuleSetPreset) {
        viewModel.addAll(preset.sources) { failure ->
            report(failure)
            if (failure == null) draft = RuleDraft(RuleMatch.RULE_SET, preset.url, preset.target, null, null, companions = preset.extra.map { it.url })
        }
    }

    private fun report(failure: Throwable?) {
        val error = (failure as? RuleListException)?.let { RuleListError(it.failure, it.detail) } ?: return
        navigator.show(Snackbar(error.text()))
    }
}
